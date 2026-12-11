package pup.app.mimir.domain

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import kotlinx.serialization.json.*
import java.io.*
import java.util.Collections
import java.nio.file.*
import java.util.zip.*

class ExecutionEngine(val runtime: ToolLocator, private val host: EngineHost, private val store: RomStore) : JobExecutor {
    override fun availability(tool: DesktopTool): String? = runtime.availability(tool)
    private val processes = ProcessRunner()
    override fun execute(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit): Long {
        store.recheck(item.stamps); token.check()
        if (item.tool == DesktopTool.Organizer) { organise(item, token); return 0 }
        if (item.tool == DesktopTool.Extract) { extractSwitch(item, token, progress); return 0 }
        if (item.tool == DesktopTool.ChdExtract) { extractChd(item, token, progress); return 0 }
        if (item.tool == DesktopTool.ChdMerge) { mergeCueBin(item, token, progress); return 0 }
        if (item.tool == DesktopTool.Verify) { verifySwitch(item, token, progress); return 0 }
        runtime.validate(item.tool, token)
        val archive = store.localPath(item.source); val target = store.localPath(item.target)
        require(archive != target) { "Output must differ from the source. Choose another output folder." }
        val expectedTarget = if (item.overwrite) item.targetStamp else null
        require(!store.exists(target.toString()) || expectedTarget != null) { "Output already exists: $target. Scan again and confirm overwrite." }
        val available = store.freeSpace(target.toString())
        val reserve = item.workspaceBytes
        require(available >= reserve) { "Not enough free space at ${target.parent}. Allow at least $reserve bytes for output and verification." }
        val workspace = store.createWorkspace(item.target)
        val temp = workspace.resolve(target.fileName)
        try {
            // A zip or 7z is unpacked into the private workspace first; the converter then reads the unpacked image.
            val source = if (item.archiveEntry != null)
                ArchiveInputs.unpack(archive, workspace.resolve("unpacked"), item.archiveEntry, item.unpackedBytes, token, progress)
            else archive
            progress(null, "Converting")
            ToolRunners.forTool(item.tool).run(JobContext(item, source, temp, workspace, token, runtime, host.keys, processes, progress, host.cpuLimit()))
            require(Files.isRegularFile(temp) && Files.size(temp) > 0) { "Converter did not create a valid output file." }
            token.check(); store.recheck(item.stamps)
            val bytes = Files.size(temp)
            progress(null, "Publishing verified output")
            store.publish(temp, target.toString(), expectedTarget, token)
            if (item.deleteSource && item.tool != DesktopTool.Patch) {
                // Check again before deleting; an external change must never be discarded.
                store.recheck(item.stamps)
                item.stamps.keys.forEach { token.check(); store.delete(it) }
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
        require(Files.isRegularFile(host.keys)) { "Import prod.keys before verifying Switch packages." }
        val source = store.localPath(item.source)
        progress(null, "Verifying")
        val request = buildJsonObject {
            put("protocol", 1); put("direction", "verify"); put("source", source.toString()); put("keys", host.keys.toString())
        }.toString()
        runNszWorker(runtime, processes, request, source.parent, token, progress)
        store.recheck(item.stamps) // the file must not have changed while it was being checked
        progress(1f, "Complete")
    }
    /**
     * Turn a CHD back into CUE/BIN (or an ISO) inside a private work folder, then move the finished
     * folder into place in one step. The CHD is checked first, and nothing existing is overwritten.
     */
    private fun extractChd(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit) {
        runtime.validate(item.tool, token)
        val source = store.localPath(item.source); val target = store.localPath(item.target)
        require(!store.exists(target.toString())) { "The folder $target already exists. Nothing was overwritten." }
        require(store.freeSpace(target.toString()) >= item.workspaceBytes) { "Not enough free space at ${target.parent}. Allow at least ${item.workspaceBytes} bytes." }
        val workspace = store.createWorkspace(item.target)
        try {
            val exe = runtime.executable("chdman").toString()
            progress(null, "Checking CHD")
            val info = processes.run(listOf(exe, "info", "-i", source.toString()), workspace, token, progress)
            val content = requireNotNull(ChdContent.fromInfo(info)) { "${source.fileName}: this kind of CHD (GD-ROM, hard disk or raw data) can't be extracted yet." }
            processes.run(listOf(exe, "verify", "-i", source.toString()), workspace, token, progress)
            val unpacked = Files.createDirectory(workspace.resolve(target.fileName))
            val name = source.fileName.toString().substringBeforeLast('.')
            val output = unpacked.resolve("$name.${content.outputExtension}")
            progress(null, "Extracting")
            val command = if (content == ChdContent.CdRom) listOf(exe, content.extractCommand, "-i", source.toString(), "-o", output.toString(), "-ob", unpacked.resolve("$name.bin").toString())
                else listOf(exe, content.extractCommand, "-i", source.toString(), "-o", output.toString())
            processes.run(host.cpuLimit().wrap(command), workspace, token, progress)
            require(Files.isRegularFile(output) && Files.size(output) > 0) { "chdman did not create the expected file." }
            token.check(); store.recheck(item.stamps)
            require(!store.exists(target.toString())) { "The folder $target appeared while extracting. Nothing was overwritten." }
            progress(null, "Publishing extracted files")
            Files.move(unpacked, target)
            progress(1f, "Complete")
        } finally {
            if (Files.exists(workspace)) Files.walk(workspace).use { stream -> stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
    /**
     * Join the track files of a CUE sheet into one BIN with a matching CUE. Everything is written in a
     * private work folder, checked, then moved into place in one step. The originals are never changed.
     */
    private fun mergeCueBin(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit) {
        val source = store.localPath(item.source); val target = store.localPath(item.target)
        require(!store.exists(target.toString())) { "The folder $target already exists. Nothing was overwritten." }
        require(store.freeSpace(target.toString()) >= item.workspaceBytes) { "Not enough free space at ${target.parent}. Allow at least ${item.workspaceBytes} bytes." }
        val trackPaths = item.tracks.map { store.localPath(it) }
        // The sheet names its files its own way (quotes, folders, capitals); match them to the real files by file name.
        fun pathFor(name: String): Path = requireNotNull(trackPaths.firstOrNull { it.fileName.toString().equals(name.replace('\\', '/').substringAfterLast('/'), true) }) { "Missing track: $name" }
        val name = source.fileName.toString().substringBeforeLast('.')
        val merged = CueMerger.merge(TextFiles.decode(Files.readAllBytes(source)).lines(), "$name.bin") { Files.size(pathFor(it)) }
        val workspace = store.createWorkspace(item.target)
        try {
            val folder = Files.createDirectory(workspace.resolve(target.fileName))
            val bin = folder.resolve("$name.bin")
            val parts = merged.files.map(::pathFor)
            val total = parts.sumOf { Files.size(it) }
            var done = 0L
            progress(0f, "Joining tracks")
            Files.newOutputStream(bin, StandardOpenOption.CREATE_NEW).use { out ->
                parts.forEach { part -> Files.newInputStream(part).use { input ->
                    val before = done
                    Hashing.copy(input, out, token) { n -> progress((before + n).toFloat() / total, "Joining tracks") }
                    done += Files.size(part)
                } }
            }
            Files.writeString(folder.resolve("$name.cue"), merged.text, StandardOpenOption.CREATE_NEW)
            progress(null, "Verifying")
            require(Files.size(bin) == total) { "The joined BIN is the wrong size. Originals kept." }
            // The joined file must hold exactly the same bytes as the tracks read one after another.
            val expected = Hashing.digest(SequenceInputStream(Collections.enumeration(parts.map { Files.newInputStream(it) })), token)
            require(expected == Hashing.digest(bin, token)) { "Joined BIN failed verification. Originals kept." }
            token.check(); store.recheck(item.stamps)
            require(!store.exists(target.toString())) { "The folder $target appeared while merging. Nothing was overwritten." }
            progress(null, "Publishing merged files")
            Files.move(folder, target)
            progress(1f, "Complete")
        } finally {
            if (Files.exists(workspace)) Files.walk(workspace).use { stream -> stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
    /** Unpack into a private work folder, then move the finished folder into place in one step. */
    private fun extractSwitch(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit) {
        runtime.validate(item.tool, token)
        val source = store.localPath(item.source); val target = store.localPath(item.target)
        require(!store.exists(target.toString())) { "The folder $target already exists. Nothing was overwritten." }
        require(store.freeSpace(target.toString()) >= item.workspaceBytes) { "Not enough free space at ${target.parent}. Allow at least ${item.workspaceBytes} bytes." }
        val workspace = store.createWorkspace(item.target)
        try {
            val unpacked = workspace.resolve(target.fileName)
            progress(null, "Extracting")
            val request = buildJsonObject {
                put("protocol", 1); put("direction", "extract"); put("source", source.toString()); put("output", unpacked.toString())
            }.toString()
            runNszWorker(runtime, processes, request, workspace, token, progress)
            token.check(); store.recheck(item.stamps)
            require(!store.exists(target.toString())) { "The folder $target appeared while extracting. Nothing was overwritten." }
            progress(null, "Publishing extracted files")
            Files.move(unpacked, target)
            progress(1f, "Complete")
        } finally {
            if (Files.exists(workspace)) Files.walk(workspace).use { stream -> stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
    private fun organise(item: WorkItem, token: StopToken) {
        val journal = host.journalDirectory.resolve("organiser-${item.id}.json")
        val completed = mutableListOf<Action>()
        host.writeJournal(journal, completed)
        try {
            for (action in item.actions) {
                token.check(); val target = action.target
                // "discard" removes the old playlist that was set aside earlier in this same job; everything else needs a free target.
                if (action.kind == "discard") require(store.isFile(target)) { "The old playlist is no longer where it was set aside: $target" }
                else require(!store.exists(target)) { "Target appeared after preview: $target" }
                host.writeJournal(journal, completed + action.copy(kind = "pending:${action.kind}"))
                when (action.kind) {
                    "mkdir" -> store.createDirectory(target)
                    "move" -> store.move(action.source, target)
                    "write" -> store.writeText(target, action.text)
                    "discard" -> store.delete(target)
                    else -> error("Unknown organiser action")
                }
                completed += action; host.writeJournal(journal, completed)
            }
            Files.deleteIfExists(journal)
        } catch (e: Exception) {
            val failures = mutableListOf<String>()
            completed.asReversed().forEach { action -> runCatching {
                val target = action.target
                when (action.kind) {
                    "move" -> store.move(target, action.source)
                    "discard" -> Unit // only ever the last step, and it fails before deleting if something is wrong
                    else -> store.delete(target)
                }
            }.onFailure { failures += action.target } }
            if (failures.isEmpty()) Files.deleteIfExists(journal)
            else throw IOException("${e.message}. Rollback incomplete: ${failures.joinToString()}. Recovery journal: $journal", e)
            throw e
        }
    }
}
