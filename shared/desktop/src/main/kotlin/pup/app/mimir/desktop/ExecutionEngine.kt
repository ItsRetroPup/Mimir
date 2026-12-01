package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import kotlinx.serialization.json.*
import java.io.*
import java.nio.file.*
import java.util.zip.*

class ExecutionEngine(val runtime: RuntimeBundle, val state: AppStorage) : JobExecutor {
    override fun availability(tool: DesktopTool): String? = runtime.availability(tool)
    private val processes = ProcessRunner()
    override fun execute(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit): Long {
        SafeFiles.recheck(item.stamps); token.check()
        if (item.tool == DesktopTool.Organizer) { organise(item, token); return 0 }
        if (item.tool == DesktopTool.Extract) { extractSwitch(item, token, progress); return 0 }
        if (item.tool == DesktopTool.Verify) { verifySwitch(item, token, progress); return 0 }
        runtime.validate(item.tool, token)
        val source = SafeFiles.checked(Path.of(item.source)); val target = SafeFiles.checked(Path.of(item.target))
        require(source != target) { "Output must differ from the source. Choose another output folder." }
        Files.createDirectories(target.parent)
        val expectedTarget = if (item.overwrite) item.targetStamp else null
        require(!Files.exists(target) || expectedTarget != null) { "Output already exists: $target. Scan again and confirm overwrite." }
        val available = Files.getFileStore(target.parent).usableSpace
        val reserve = item.workspaceBytes
        require(available >= reserve) { "Not enough free space at ${target.parent}. Allow at least $reserve bytes for output and verification." }
        val workspace = Files.createTempDirectory(target.parent, ".mimir-")
        val temp = workspace.resolve(target.fileName)
        try {
            progress(null, "Converting")
            ToolRunners.forTool(item.tool).run(JobContext(item, source, temp, workspace, token, runtime, state.keys, processes, progress, CpuLimit.from(state.loadPreferences())))
            require(Files.isRegularFile(temp) && Files.size(temp) > 0) { "Converter did not create a valid output file." }
            token.check(); SafeFiles.recheck(item.stamps)
            val bytes = Files.size(temp)
            progress(null, "Publishing verified output")
            SafeFiles.publish(temp, target, expectedTarget, token)
            if (item.deleteSource && item.tool != DesktopTool.Patch) {
                // Check again before deleting; an external change must never be discarded.
                SafeFiles.recheck(item.stamps)
                item.stamps.keys.forEach { token.check(); Files.delete(SafeFiles.checked(Path.of(it))) }
            }
            progress(1f, "Complete")
            return bytes
        } finally {
            // Delete only this job's private workspace, never library folders.
            if (Files.exists(workspace)) Files.walk(workspace).use { stream -> stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
    /** Read-only check of an NSP/NSZ: nothing is written, moved or deleted. */
    private fun verifySwitch(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit) {
        runtime.validate(item.tool, token)
        require(Files.isRegularFile(state.keys)) { "Import prod.keys before verifying Switch packages." }
        val source = SafeFiles.checked(Path.of(item.source))
        progress(null, "Verifying")
        val request = buildJsonObject {
            put("protocol", 1); put("direction", "verify"); put("source", source.toString()); put("keys", state.keys.toString())
        }.toString()
        runNszWorker(runtime, processes, request, source.parent, token, progress)
        SafeFiles.recheck(item.stamps) // the file must not have changed while it was being checked
        progress(1f, "Complete")
    }
    /** Unpack into a private work folder, then move the finished folder into place in one step. */
    private fun extractSwitch(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit) {
        runtime.validate(item.tool, token)
        val source = SafeFiles.checked(Path.of(item.source)); val target = SafeFiles.checked(Path.of(item.target))
        require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "The folder $target already exists. Nothing was overwritten." }
        Files.createDirectories(target.parent)
        require(Files.getFileStore(target.parent).usableSpace >= item.workspaceBytes) { "Not enough free space at ${target.parent}. Allow at least ${item.workspaceBytes} bytes." }
        val workspace = Files.createTempDirectory(target.parent, ".mimir-")
        try {
            val unpacked = workspace.resolve(target.fileName)
            progress(null, "Extracting")
            val request = buildJsonObject {
                put("protocol", 1); put("direction", "extract"); put("source", source.toString()); put("output", unpacked.toString())
            }.toString()
            runNszWorker(runtime, processes, request, workspace, token, progress)
            token.check(); SafeFiles.recheck(item.stamps)
            require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "The folder $target appeared while extracting. Nothing was overwritten." }
            progress(null, "Publishing extracted files")
            Files.move(unpacked, target)
            progress(1f, "Complete")
        } finally {
            if (Files.exists(workspace)) Files.walk(workspace).use { stream -> stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
    private fun organise(item: WorkItem, token: StopToken) {
        val journal = state.directory.resolve("organiser-${item.id}.json")
        val completed = mutableListOf<Action>()
        state.writeJournal(journal, completed)
        try {
            for (action in item.actions) {
                token.check(); val target = SafeFiles.checked(Path.of(action.target))
                // "discard" removes the old playlist that was set aside earlier in this same job; everything else needs a free target.
                if (action.kind == "discard") require(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) { "The old playlist is no longer where it was set aside: $target" }
                else require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "Target appeared after preview: $target" }
                state.writeJournal(journal, completed + action.copy(kind = "pending:${action.kind}"))
                when (action.kind) {
                    "mkdir" -> Files.createDirectory(target)
                    "move" -> Files.move(SafeFiles.checked(Path.of(action.source)), target)
                    "write" -> Files.writeString(target, action.text, StandardOpenOption.CREATE_NEW)
                    "discard" -> Files.delete(target)
                    else -> error("Unknown organiser action")
                }
                completed += action; state.writeJournal(journal, completed)
            }
            Files.deleteIfExists(journal)
        } catch (e: Exception) {
            val failures = mutableListOf<String>()
            completed.asReversed().forEach { action -> runCatching {
                val target = Path.of(action.target)
                when (action.kind) {
                    "move" -> Files.move(target, Path.of(action.source))
                    "discard" -> Unit // only ever the last step, and it fails before deleting if something is wrong
                    else -> Files.delete(target)
                }
            }.onFailure { failures += action.target } }
            if (failures.isEmpty()) Files.deleteIfExists(journal)
            else throw IOException("${e.message}. Rollback incomplete: ${failures.joinToString()}. Recovery journal: $journal", e)
            throw e
        }
    }
}
