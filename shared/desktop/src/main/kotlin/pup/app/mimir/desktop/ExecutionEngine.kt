package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import kotlinx.serialization.json.*
import java.io.*
import java.nio.file.*
import java.util.zip.*

class ExecutionEngine(val runtime: RuntimeBundle, val state: AppStorage) {
    private val processes = ProcessRunner()
    fun execute(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit): Long {
        SafeFiles.recheck(item.stamps); token.check()
        if (item.tool == DesktopTool.Organizer) { organise(item, token); return 0 }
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
            when (item.tool) {
                DesktopTool.Archive -> archive(item, source, temp, token, progress)
                DesktopTool.Patch -> patch(item, source, temp, token)
                DesktopTool.Xiso -> xiso(source, temp, token, progress)
                DesktopTool.Chd -> {
                    processes.run(listOf(runtime.executable("chdman").toString(), item.discMode, "-i", source.toString(), "-o", temp.toString()), source.parent, token, progress)
                    progress(null, "Verifying CHD")
                    processes.run(listOf(runtime.executable("chdman").toString(), "verify", "-i", temp.toString()), workspace, token, progress)
                }
                DesktopTool.Rvz -> {
                    val exe = runtime.executable("dolphin-tool").toString()
                    processes.run(listOf(exe, "convert", "-i", source.toString(), "-o", temp.toString(), "-f", "rvz", "-b", "131072", "-c", "zstd", "-l", "5"), workspace, token, progress)
                    progress(null, "Verifying RVZ")
                    val restored = workspace.resolve("verification.iso")
                    processes.run(listOf(exe, "convert", "-i", temp.toString(), "-o", restored.toString(), "-f", "iso"), workspace, token, progress)
                    require(SafeFiles.digest(source, token) == SafeFiles.digest(restored, token)) { "RVZ round-trip verification failed. Original kept." }
                }
                DesktopTool.Zcci -> {
                    val exe = runtime.executable("azahar-compress").toString()
                    processes.run(listOf(exe, "-c", source.toString(), "-o", workspace.toString()), workspace, token, progress)
                    val generated = workspace.resolve(source.fileName.toString().substringBeforeLast('.') + ".zcci")
                    if (generated != temp) Files.move(generated, temp)
                    progress(null, "Verifying ZCCI")
                    val verifyDir = Files.createDirectory(workspace.resolve("verify"))
                    processes.run(listOf(exe, "-x", temp.toString(), "-o", verifyDir.toString()), workspace, token, progress)
                    val restored = Files.list(verifyDir).use { it.filter { p -> Files.isRegularFile(p) }.toList().single() }
                    require(SafeFiles.digest(source, token) == SafeFiles.digest(restored, token)) { "ZCCI round-trip verification failed. Original kept." }
                }
                DesktopTool.Nsz, DesktopTool.Nsp -> {
                    val keys = state.keys
                    require(Files.isRegularFile(keys)) { "Import prod.keys before converting Switch packages." }
                    val request = buildJsonObject {
                        put("protocol", 1); put("direction", if (item.tool == DesktopTool.Nsz) "compress" else "decompress")
                        put("source", source.toString()); put("output", temp.toString()); put("keys", keys.toString())
                    }.toString()
                    val result = processes.run(listOf(runtime.python().toString(), "-I", "-B", runtime.root.resolve("worker/nsz_worker.py").toString()), workspace, token, progress,
                        mapOf("PYTHONNOUSERSITE" to "1"), request)
                    require(result.lineSequence().any { line -> runCatching { Json.parseToJsonElement(line).jsonObject["verified"]?.jsonPrimitive?.boolean == true }.getOrDefault(false) }) { "Switch converter did not confirm verification." }
                }
                else -> error("Unsupported tool")
            }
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
    private fun archive(item: WorkItem, source: Path, temp: Path, token: StopToken, progress: (Float?, String) -> Unit) {
        if (item.format == "7z") {
            SevenZOutputFile(temp.toFile()).use { zip ->
                zip.putArchiveEntry(zip.createArchiveEntry(source.toFile(), source.fileName.toString()))
                Files.newInputStream(source).use { input ->
                    SafeFiles.copy(input, object : OutputStream() { override fun write(b: Int) = zip.write(b); override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len) }, token) { n -> progress(n.toFloat() / Files.size(source), "Archiving") }
                }; zip.closeArchiveEntry()
            }
            progress(null, "Verifying archive")
            SevenZFile.builder().setFile(temp.toFile()).get().use { zip ->
                val entry = requireNotNull(zip.nextEntry) { "Archive is empty." }
                require(entry.name == source.fileName.toString() && entry.size == Files.size(source)) { "Archive metadata mismatch." }
                val hash = SafeFiles.digest(object : InputStream() { override fun read() = zip.read(); override fun read(b: ByteArray, off: Int, len: Int) = zip.read(b, off, len) }, token)
                require(hash == SafeFiles.digest(source, token) && zip.nextEntry == null) { "Archive verification failed." }
            }
        } else {
            ZipOutputStream(Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW)).use { zip ->
                zip.putNextEntry(ZipEntry(source.fileName.toString()))
                Files.newInputStream(source).use { SafeFiles.copy(it, zip, token) { n -> progress(n.toFloat() / Files.size(source), "Archiving") } }
                zip.closeEntry()
            }
            progress(null, "Verifying archive")
            ZipFile(temp.toFile()).use { zip ->
                val entry = zip.entries().toList().single()
                require(entry.name == source.fileName.toString() && entry.size == Files.size(source)) { "Archive metadata mismatch." }
                require(zip.getInputStream(entry).use { SafeFiles.digest(it, token) } == SafeFiles.digest(source, token)) { "Archive verification failed." }
            }
        }
    }
    private fun patch(item: WorkItem, source: Path, temp: Path, token: StopToken) {
        val limit = minOf(512L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 6)
        val zipped = source.toString().endsWith(".zip", true)
        val entry = if (zipped) ZippedRom.largestEntry(ensureActive = token::check) { Files.newInputStream(source) } else null
        require((entry?.size ?: Files.size(source)) <= limit) { "ROM exceeds the safe patching memory limit ($limit bytes)." }
        token.check()
        val bytes = if (entry != null) Files.newInputStream(source).use { ZippedRom.read(it, entry.name) } else Files.readAllBytes(source)
        val patched = RomPatcher.apply(bytes, Files.readAllBytes(Path.of(item.patch!!)))
        token.check()
        if (entry != null) {
            val name = RomPatcher.outputFileName(entry.name.substringAfterLast('/'), Path.of(item.patch).fileName.toString())
            Files.write(temp, ZippedRom.zip(name, patched), StandardOpenOption.CREATE_NEW)
        } else Files.write(temp, patched, StandardOpenOption.CREATE_NEW)
    }
    private fun xiso(source: Path, temp: Path, token: StopToken, progress: (Float?, String) -> Unit) {
        RandomAccessFile(source.toFile(), "r").use { input ->
            require(Xiso.findPartitionOffset(LocalImage(input), input.length()) in Xiso.REDUMP_PARTITION_OFFSETS) { "This file is already an XISO or is not a supported Redump image." }
            Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW).use { output -> Xiso.rewrite(LocalImage(input), input.length(), output, { progress(it, "Repacking Xbox image") }, token::check) }
            progress(null, "Verifying Xbox game files")
            val original = Xiso.contentDigest(LocalImage(input), input.length(), token::check)
            RandomAccessFile(temp.toFile(), "r").use { result ->
                require(original.contentEquals(Xiso.contentDigest(LocalImage(result), result.length(), token::check))) { "Xbox file verification failed. Original kept." }
            }
        }
    }
    private fun organise(item: WorkItem, token: StopToken) {
        val journal = state.directory.resolve("organiser-${item.id}.json")
        val completed = mutableListOf<Action>()
        state.writeJournal(journal, completed)
        try {
            for (action in item.actions) {
                token.check(); val target = SafeFiles.checked(Path.of(action.target))
                require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "Target appeared after preview: $target" }
                state.writeJournal(journal, completed + action.copy(kind = "pending:${action.kind}"))
                when (action.kind) {
                    "mkdir" -> Files.createDirectory(target)
                    "move" -> Files.move(SafeFiles.checked(Path.of(action.source)), target)
                    "write" -> Files.writeString(target, action.text, StandardOpenOption.CREATE_NEW)
                    else -> error("Unknown organiser action")
                }
                completed += action; state.writeJournal(journal, completed)
            }
            Files.deleteIfExists(journal)
        } catch (e: Exception) {
            val failures = mutableListOf<String>()
            completed.asReversed().forEach { action -> runCatching {
                val target = Path.of(action.target)
                if (action.kind == "move") Files.move(target, Path.of(action.source)) else Files.delete(target)
            }.onFailure { failures += action.target } }
            if (failures.isEmpty()) Files.deleteIfExists(journal)
            else throw IOException("${e.message}. Rollback incomplete: ${failures.joinToString()}. Recovery journal: $journal", e)
            throw e
        }
    }
}
