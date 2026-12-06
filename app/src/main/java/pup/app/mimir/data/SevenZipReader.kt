package pup.app.mimir.data

import org.apache.commons.compress.MemoryLimitException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.IOException
import java.io.InputStream
import java.nio.channels.SeekableByteChannel

/** Reads the files inside a 7z archive, one after another, without extracting anything to disk. */
internal object SevenZipReader {
    /** Cap on memory a 7z may ask for, so a hostile archive cannot request a huge decompression dictionary. */
    private const val MEMORY_LIMIT_KB = 512 * 1024

    /**
     * Calls [block] for each file in the archive, in order. [block] must read what it needs from its
     * stream before returning. Problems a person can act on are rethrown with a plain-language message.
     */
    fun forEachEntry(channel: SeekableByteChannel, checkActive: () -> Unit, block: (name: String, data: InputStream) -> Unit) {
        try {
            SevenZFile.builder().setSeekableByteChannel(channel).setMaxMemoryLimitKb(MEMORY_LIMIT_KB).get().use { archive ->
                val data = object : InputStream() {
                    override fun read(): Int = archive.read()
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = archive.read(buffer, offset, length)
                }
                while (true) {
                    checkActive()
                    val entry = archive.nextEntry ?: break
                    if (!entry.isDirectory && !entry.isAntiItem) block(entry.name, data)
                }
            }
        } catch (error: PasswordRequiredException) {
            throw IOException("Password-protected 7z archives are not supported.", error)
        } catch (error: MemoryLimitException) {
            throw IOException("This 7z needs more memory than Mimir allows (its compression dictionary is too large).", error)
        }
    }
}
