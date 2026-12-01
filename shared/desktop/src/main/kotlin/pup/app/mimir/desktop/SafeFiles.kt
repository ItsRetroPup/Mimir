package pup.app.mimir.desktop

import pup.app.mimir.domain.*

import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.io.*

object SafeFiles {
    fun checked(path: Path): Path {
        var p = path.toAbsolutePath().normalize()
        // macOS exposes system temp locations through /var and /tmp aliases.
        if (System.getProperty("os.name").lowercase().contains("mac")) {
            for (alias in listOf("/var", "/tmp", "/etc")) {
                val prefix = Path.of(alias)
                if (p.startsWith(prefix)) { p = Path.of("/private$alias").resolve(prefix.relativize(p)); break }
            }
        }
        var part: Path? = p
        // Top-level folders (/home, /var, C:\Users...) are skipped: some systems make them links
        // (e.g. /home -> /var/home on Bazzite), and the user did not choose them. Every folder
        // below that is still checked.
        while (part != null && part.parent != null) {
            require(!Files.isSymbolicLink(part)) { "Symbolic links are not supported: $part" }
            part = part.parent
        }
        return p
    }
    fun inside(root: Path, relative: String): Path {
        val base = checked(root)
        val p = checked(base.resolve(relative))
        require(p.startsWith(base)) { "Path leaves the selected folder: $relative" }
        return p
    }
    fun stamp(path: Path): Stamp {
        val p = checked(path)
        val attrs = Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        require(attrs.isRegularFile) { "Not a regular file: $p" }
        return Stamp(attrs.size(), attrs.lastModifiedTime().toMillis(), attrs.fileKey()?.toString().orEmpty())
    }
    fun recheck(stamps: Map<String, Stamp>) {
        stamps.forEach { (path, expected) -> require(stamp(Path.of(path)) == expected) { "File changed since preview: $path. Scan again." } }
    }
    fun digest(path: Path, token: StopToken): String = Files.newInputStream(checked(path)).use { digest(it, token) }
    fun digest(input: InputStream, token: StopToken): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024)
        while (true) { token.check(); val n = input.read(buffer); if (n < 0) break; md.update(buffer, 0, n) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    fun copy(input: InputStream, output: OutputStream, token: StopToken, onBytes: (Long) -> Unit = {}) {
        val buffer = ByteArray(1024 * 1024); var total = 0L
        while (true) { token.check(); val n = input.read(buffer); if (n < 0) break; output.write(buffer, 0, n); total += n; onBytes(total) }
    }
    fun force(path: Path) { java.nio.channels.FileChannel.open(path, StandardOpenOption.WRITE).use { it.force(true) } }
    /** Never replace an unreviewed target. Keep a recoverable backup during an explicit overwrite. */
    fun publish(temp: Path, target: Path, expected: Stamp?, token: StopToken) {
        token.check(); checked(target); force(temp)
        if (expected == null) {
            require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "Output appeared since preview: $target" }
            // Plain move retains no-replace semantics; ATOMIC_MOVE may overwrite on some providers.
            Files.move(temp, target)
        } else {
            require(stamp(target) == expected) { "Output changed since preview: $target" }
            val backup = target.resolveSibling(".${target.fileName}.mimir-backup-${java.util.UUID.randomUUID()}")
            Files.move(target, backup)
            try { Files.move(temp, target) }
            catch (e: Exception) {
                runCatching { Files.move(backup, target) }.onFailure { e.addSuppressed(IOException("Original remains at $backup", it)) }
                throw e
            }
            Files.delete(backup)
        }
    }
    fun privateDirectory(path: Path): Path {
        Files.createDirectories(path)
        runCatching { Files.setPosixFilePermissions(path, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) }
        return path
    }
}

class LocalImage(private val file: RandomAccessFile) : pup.app.mimir.domain.ImageReader {
    override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        require(position >= 0 && position <= file.length() - length) { "Image is truncated or corrupt." }
        file.seek(position); file.readFully(buffer, offset, length)
    }
}
