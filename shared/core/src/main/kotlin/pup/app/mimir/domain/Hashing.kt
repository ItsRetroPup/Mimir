package pup.app.mimir.domain

import java.io.InputStream
import java.io.RandomAccessFile
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** Reading and copying big files in chunks, checking for "stop" between chunks so cancelling is quick. */
object Hashing {
    fun digest(path: Path, token: StopToken): String = Files.newInputStream(path).use { digest(it, token) }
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
}

/** Reads an image file at any position, for the scanners that peek inside disc and cartridge images. */
class LocalImage(private val file: RandomAccessFile) : ImageReader {
    override fun readFully(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        require(position >= 0 && position <= file.length() - length) { "Image is truncated or corrupt." }
        file.seek(position); file.readFully(buffer, offset, length)
    }
}
