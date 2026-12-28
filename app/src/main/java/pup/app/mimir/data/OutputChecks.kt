package pup.app.mimir.data

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Checks that a new file really holds the original game, before the original may be deleted. A digest is a
 * short fingerprint: if two files have the same one, their contents are the same.
 */
internal object OutputChecks {
    fun newDigest(): MessageDigest = MessageDigest.getInstance("SHA-1")

    fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }

    fun digest(input: InputStream, checkStopped: () -> Unit = {}): String {
        val digest = newDigest()
        val buffer = ByteArray(1 shl 20)
        while (true) {
            checkStopped()
            val count = input.read(buffer)
            if (count < 0) return digest.hex()
            digest.update(buffer, 0, count)
        }
    }

    /** True when the ZIP holds one file, called [entryName], whose contents have the digest [expected]. */
    fun zipHolds(input: InputStream, entryName: String, expected: String, checkStopped: () -> Unit = {}): Boolean =
        ZipInputStream(input).use { zip ->
            zip.nextEntry?.name == entryName && digest(zip, checkStopped) == expected && zip.nextEntry == null
        }

    /** The same check for a 7z archive. */
    fun sevenZipHolds(file: File, entryName: String, expected: String, checkStopped: () -> Unit = {}): Boolean =
        SevenZFile.builder().setFile(file).get().use { archive ->
            val entry = archive.nextEntry ?: return@use false
            val contents = object : InputStream() {
                override fun read(): Int = archive.read()
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int = archive.read(buffer, offset, length)
            }
            entry.name == entryName && digest(contents, checkStopped) == expected && archive.nextEntry == null
        }

    /** The SHA-1 that "dolphin-tool verify -a sha1" printed, or null when there isn't one. */
    fun sha1In(toolOutput: String): String? =
        toolOutput.lineSequence().map { it.trim().lowercase() }.lastOrNull { it.matches(Regex("[0-9a-f]{40}")) }
}
