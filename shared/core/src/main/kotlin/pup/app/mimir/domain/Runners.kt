package pup.app.mimir.domain

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import kotlinx.serialization.json.*
import java.io.*
import java.nio.file.*
import java.util.zip.*

/**
 * Everything a tool needs to convert one file: what to read, where to write, and helpers.
 * The engine prepares this (safety checks, private workspace) so tools only do the conversion.
 */
class JobContext(
    val item: WorkItem,
    val source: Path,
    /** Where the tool must write its result. The engine verifies and publishes it afterwards. */
    val temp: Path,
    val workspace: Path,
    val token: StopToken,
    val runtime: ToolLocator,
    val keys: Path,
    val processes: ProcessRunner,
    val progress: (Float?, String) -> Unit,
    /** How much of the computer the converter may use (taken from Settings when the job starts). */
    val cpu: CpuLimit = CpuLimit(),
)

/** One conversion tool. To add a tool: write a runner, then register it in [ToolRunners]. */
fun interface ToolRunner { fun run(ctx: JobContext) }

object ToolRunners {
    private val runners: Map<DesktopTool, ToolRunner> = mapOf(
        DesktopTool.Archive to ToolRunner { archive(it.item, it.source, it.temp, it.token, it.progress) },
        DesktopTool.Patch to ToolRunner { patch(it.item, it.source, it.temp, it.token) },
        DesktopTool.Xiso to ToolRunner { xiso(it.source, it.temp, it.token, it.progress) },
        DesktopTool.Chd to ToolRunner(::runChd),
        DesktopTool.ChdUpgrade to ToolRunner(::runChdUpgrade),
        DesktopTool.Rvz to ToolRunner(::runRvz),
        DesktopTool.RvzRestore to ToolRunner(::runRvzRestore),
        DesktopTool.Zcci to ToolRunner(::runZcci),
        DesktopTool.Nsz to ToolRunner(::runSwitch),
        DesktopTool.Nsp to ToolRunner(::runSwitch),
        DesktopTool.Create to ToolRunner(::runCreate),
    )
    fun forTool(tool: DesktopTool): ToolRunner = runners[tool] ?: error("Unsupported tool")
}

private fun runChd(ctx: JobContext) = with(ctx) {
    val exe = runtime.executable("chdman").toString()
    processes.run(cpu.wrap(listOf(exe, item.discMode, "-i", source.toString(), "-o", temp.toString()) + cpu.chdmanArgs()), source.parent, token, progress)
    progress(null, "Verifying CHD")
    processes.run(cpu.wrap(listOf(exe, "verify", "-i", temp.toString())), workspace, token, progress)
    Unit
}

/** Rewrites an older CHD as version 5 with `chdman copy`, then checks the result. */
private fun runChdUpgrade(ctx: JobContext) = with(ctx) {
    val exe = runtime.executable("chdman").toString()
    processes.run(cpu.wrap(listOf(exe, "copy", "-i", source.toString(), "-o", temp.toString()) + cpu.chdmanArgs()), source.parent, token, progress)
    progress(null, "Verifying CHD")
    processes.run(cpu.wrap(listOf(exe, "verify", "-i", temp.toString())), workspace, token, progress)
    Unit
}

private fun runRvz(ctx: JobContext) = with(ctx) {
    val exe = runtime.executable("dolphin-tool").toString()
    processes.run(listOf(exe, "convert", "-i", source.toString(), "-o", temp.toString(), "-f", "rvz", "-b", "131072", "-c", "zstd", "-l", "5"), workspace, token, progress)
    progress(null, "Verifying RVZ")
    val restored = workspace.resolve("verification.iso")
    processes.run(listOf(exe, "convert", "-i", temp.toString(), "-o", restored.toString(), "-f", "iso"), workspace, token, progress)
    require(Hashing.digest(source, token) == Hashing.digest(restored, token)) { "RVZ round-trip verification failed. Original kept." }
}

/** Turns an RVZ back into a full ISO. dolphin-tool stops with an error if the RVZ is damaged, so a bad file never leaves a half-made ISO behind. */
private fun runRvzRestore(ctx: JobContext) = with(ctx) {
    val exe = runtime.executable("dolphin-tool").toString()
    processes.run(listOf(exe, "convert", "-i", source.toString(), "-o", temp.toString(), "-f", "iso"), workspace, token, progress)
}

private fun runZcci(ctx: JobContext) = with(ctx) {
    val exe = runtime.executable("azahar-compress").toString()
    processes.run(listOf(exe, "-c", source.toString(), "-o", workspace.toString()), workspace, token, progress)
    val generated = workspace.resolve(source.fileName.toString().substringBeforeLast('.') + ".zcci")
    if (generated != temp) Files.move(generated, temp)
    progress(null, "Verifying ZCCI")
    val verifyDir = Files.createDirectory(workspace.resolve("verify"))
    processes.run(listOf(exe, "-x", temp.toString(), "-o", verifyDir.toString()), workspace, token, progress)
    val restored = Files.list(verifyDir).use { it.filter { p -> Files.isRegularFile(p) }.toList().single() }
    require(Hashing.digest(source, token) == Hashing.digest(restored, token)) { "ZCCI round-trip verification failed. Original kept." }
}

private fun runSwitch(ctx: JobContext) = with(ctx) {
    require(Files.isRegularFile(keys)) { "Import prod.keys before converting Switch packages." }
    val request = buildJsonObject {
        put("protocol", 1); put("direction", if (item.tool == DesktopTool.Nsz) "compress" else "decompress")
        put("source", source.toString()); put("output", temp.toString()); put("keys", keys.toString())
        if (item.tool == DesktopTool.Nsz) putJsonObject("options") {
            put("mode", item.nsz.mode); put("level", item.nsz.level); put("blockExponent", item.nsz.blockExponent)
            put("threads", item.nsz.threads); put("longDistance", item.nsz.longDistance); put("fixPadding", item.nsz.fixPadding)
        }
    }.toString()
    runNszWorker(runtime, processes, request, workspace, token, progress)
}

private fun runCreate(ctx: JobContext) = with(ctx) {
    val request = buildJsonObject {
        put("protocol", 1); put("direction", "create"); put("output", temp.toString()); put("keys", keys.toString())
        putJsonArray("files") { item.tracks.forEach { add(it) } }
        put("fixPadding", item.nsz.fixPadding)
    }.toString()
    runNszWorker(runtime, processes, request, workspace, token, progress)
}

/** Run the bundled Python worker for one request and require it to report "verified". */
fun runNszWorker(runtime: ToolLocator, processes: ProcessRunner, request: String, directory: Path, token: StopToken, progress: (Float?, String) -> Unit) {
    val result = processes.run(listOf(runtime.python().toString(), "-I", "-B", runtime.root.resolve("worker/nsz_worker.py").toString()), directory, token, progress,
        mapOf("PYTHONNOUSERSITE" to "1"), request)
    require(result.lineSequence().any { line -> runCatching { Json.parseToJsonElement(line).jsonObject["verified"]?.jsonPrimitive?.boolean == true }.getOrDefault(false) }) { "Switch converter did not confirm verification." }
}

private fun archive(item: WorkItem, source: Path, temp: Path, token: StopToken, progress: (Float?, String) -> Unit) {
    if (item.format == "7z") {
        SevenZOutputFile(temp.toFile()).use { zip ->
            zip.putArchiveEntry(zip.createArchiveEntry(source.toFile(), source.fileName.toString()))
            Files.newInputStream(source).use { input ->
                Hashing.copy(input, object : OutputStream() { override fun write(b: Int) = zip.write(b); override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len) }, token) { n -> progress(n.toFloat() / Files.size(source), "Archiving") }
            }; zip.closeArchiveEntry()
        }
        progress(null, "Verifying archive")
        SevenZFile.builder().setFile(temp.toFile()).get().use { zip ->
            val entry = requireNotNull(zip.nextEntry) { "Archive is empty." }
            require(entry.name == source.fileName.toString() && entry.size == Files.size(source)) { "Archive metadata mismatch." }
            val hash = Hashing.digest(object : InputStream() { override fun read() = zip.read(); override fun read(b: ByteArray, off: Int, len: Int) = zip.read(b, off, len) }, token)
            require(hash == Hashing.digest(source, token) && zip.nextEntry == null) { "Archive verification failed." }
        }
    } else {
        ZipOutputStream(Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW)).use { zip ->
            zip.putNextEntry(ZipEntry(source.fileName.toString()))
            Files.newInputStream(source).use { Hashing.copy(it, zip, token) { n -> progress(n.toFloat() / Files.size(source), "Archiving") } }
            zip.closeEntry()
        }
        progress(null, "Verifying archive")
        ZipFile(temp.toFile()).use { zip ->
            val entry = zip.entries().toList().single()
            require(entry.name == source.fileName.toString() && entry.size == Files.size(source)) { "Archive metadata mismatch." }
            require(zip.getInputStream(entry).use { Hashing.digest(it, token) } == Hashing.digest(source, token)) { "Archive verification failed." }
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

/** What kind of disc a CHD holds, read from the metadata tags that `chdman info` prints. */
enum class ChdContent(val extractCommand: String, val outputExtension: String) {
    CdRom("extractcd", "cue"), Dvd("extractdvd", "iso");

    companion object {
        /** Null when the CHD is a kind Mimir cannot extract yet (GD-ROM, hard disk, raw data). */
        fun fromInfo(info: String): ChdContent? {
            val tags = Regex("""Tag='([^']+)'""").findAll(info).map { it.groupValues[1] }.toSet()
            return when {
                tags.any { it in setOf("CHGD", "CHGT", "GDDD") } -> null // GD-ROM and hard-disk CHDs
                tags.any { it in setOf("CHT2", "CHTR", "CHCD") } -> CdRom
                tags.contains("DVD ") -> Dvd
                else -> null
            }
        }
    }
}
