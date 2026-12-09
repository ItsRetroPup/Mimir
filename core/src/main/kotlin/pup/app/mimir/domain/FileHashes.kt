package pup.app.mimir.domain

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * The four fingerprints ROM databases use. CRC32, MD5 and SHA-1 are what No-Intro and Redump list,
 * and SHA-256 is the strong one. [size] is in bytes.
 */
@Serializable
data class FileHashes(val size: Long, val crc32: String, val md5: String, val sha1: String, val sha256: String) {
    companion object {
        /** Reads the file once and computes all four hashes together, so a big file is not read four times. */
        fun compute(path: Path, token: StopToken, onBytes: (Long) -> Unit = {}): FileHashes {
            val crc = CRC32(); val md5 = MessageDigest.getInstance("MD5"); val sha1 = MessageDigest.getInstance("SHA-1"); val sha256 = MessageDigest.getInstance("SHA-256")
            var total = 0L
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    token.check()
                    val n = input.read(buffer); if (n < 0) break
                    crc.update(buffer, 0, n); md5.update(buffer, 0, n); sha1.update(buffer, 0, n); sha256.update(buffer, 0, n)
                    total += n; onBytes(total)
                }
            }
            fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
            return FileHashes(total, "%08x".format(crc.value), hex(md5.digest()), hex(sha1.digest()), hex(sha256.digest()))
        }
    }
}
