package pup.app.mimir.domain

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.ZipFile

/**
 * Lets a converter take a disc image that sits inside a .zip or .7z.
 *
 * The converters (chdman, dolphin-tool) only read ordinary files, so the engine unpacks the archive
 * into the job's private work folder first and points the converter at the unpacked file. The archive
 * itself is never changed. Nothing here is a real "extract" tool: it exists to feed a converter.
 */
object ArchiveInputs {
    class Entry(val name: String, val size: Long)

    fun isArchive(fileName: String): Boolean = fileName.substringAfterLast('.', "").lowercase() in setOf("zip", "7z")

    /** Every file inside the archive (folders left out), with its recorded size. */
    fun list(archive: Path): List<Entry> =
        if (archive.fileName.toString().endsWith(".7z", true)) {
            SevenZFile.builder().setFile(archive.toFile()).get().use { z -> z.entries.filter { !it.isDirectory }.map { Entry(it.name, it.size) } }
        } else {
            ZipFile(archive.toFile()).use { z -> z.entries().asSequence().filter { !it.isDirectory }.map { Entry(it.name, it.size) }.toList() }
        }

    /**
     * Picks the one file a converter should be pointed at. Disc sheets (.cue, .gdi) win over a bare image,
     * because they pull their track files along. Returns null when nothing fits, and throws when two
     * files fit equally well, so Mimir never guesses which game you meant.
     */
    fun primary(entries: List<Entry>, extensions: Set<String>): Entry? {
        fun ext(e: Entry) = e.name.substringAfterLast('.', "").lowercase()
        val candidates = entries.filter { ext(it) in extensions }
        for (group in listOf(setOf("cue", "gdi"), extensions - setOf("cue", "gdi"))) {
            val found = candidates.filter { ext(it) in group }
            require(found.size <= 1) { "More than one disc image inside (${found.joinToString { it.name.substringAfterLast('/') }}); unpack it yourself first." }
            if (found.isNotEmpty()) return found.single()
        }
        return null
    }

    /**
     * True when the archive holds nothing but the one game we convert: the image itself, or a disc sheet with its
     * track files. Only then may "delete originals" remove the archive. Anything else inside (covers, notes,
     * saves, another game) means the archive is kept, because deleting it would lose those files.
     */
    fun holdsOnlyTheGame(entries: List<Entry>, extensions: Set<String>): Boolean {
        val trackFiles = setOf("bin", "img", "raw", "sub")
        val primary = runCatching { primary(entries, extensions) }.getOrNull() ?: return false
        val primaryExt = primary.name.substringAfterLast('.', "").lowercase()
        if (primaryExt !in setOf("cue", "gdi")) return entries.size == 1
        return entries.all { it === primary || it.name.substringAfterLast('.', "").lowercase() in trackFiles }
    }

    /**
     * Unpacks every file of [archive] into [into] and returns the path of [primaryName] there. Entry names that
     * try to leave the folder (../, absolute paths) are refused, and the number of bytes written is counted
     * as it goes, so an archive that lies about its size can't fill the disk beyond [maxBytes].
     */
    fun unpack(archive: Path, into: Path, primaryName: String, maxBytes: Long, token: StopToken, progress: (Float?, String) -> Unit): Path {
        Files.createDirectories(into)
        val root = into.toAbsolutePath().normalize()
        var written = 0L
        fun target(name: String): Path {
            val path = root.resolve(name.replace('\\', '/').trimStart('/')).normalize()
            require(path.startsWith(root) && path != root) { "The archive contains an unsafe path: $name" }
            return path
        }
        fun copy(input: java.io.InputStream, name: String) {
            val out = target(name)
            Files.createDirectories(out.parent)
            Files.newOutputStream(out, StandardOpenOption.CREATE_NEW).use { sink ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    token.check()
                    val n = input.read(buffer); if (n < 0) break
                    written += n
                    require(written <= maxBytes) { "The archive unpacks to more than the ${maxBytes} bytes expected. It was not used." }
                    sink.write(buffer, 0, n)
                    progress((written.toFloat() / maxBytes).coerceAtMost(1f), "Unpacking archive")
                }
            }
        }
        if (archive.fileName.toString().endsWith(".7z", true)) {
            SevenZFile.builder().setFile(archive.toFile()).get().use { z ->
                while (true) {
                    val entry = z.nextEntry ?: break
                    if (entry.isDirectory) continue
                    copy(object : java.io.InputStream() {
                        override fun read() = z.read()
                        override fun read(b: ByteArray, off: Int, len: Int) = z.read(b, off, len)
                    }, entry.name)
                }
            }
        } else {
            ZipFile(archive.toFile()).use { z ->
                for (entry in z.entries()) { if (entry.isDirectory) continue; z.getInputStream(entry).use { copy(it, entry.name) } }
            }
        }
        val result = target(primaryName)
        require(Files.isRegularFile(result)) { "The disc image wasn't found after unpacking." }
        return result
    }
}
