package pup.app.mimir.data

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object RomArchiveWriter {
    fun writeZip(input: InputStream, output: OutputStream, entryName: String, checkStopped: () -> Unit) {
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(entryName))
            copyStream(input, zip::write, checkStopped)
            zip.closeEntry()
        }
    }

    fun writeSevenZip(input: InputStream, file: File, entryName: String, checkStopped: () -> Unit) {
        SevenZOutputFile(file).use { archive ->
            archive.setContentCompression(SevenZMethod.LZMA2)
            archive.putArchiveEntry(SevenZArchiveEntry().apply { name = entryName })
            copyStream(input, archive::write, checkStopped)
            archive.closeArchiveEntry()
        }
    }

    private fun copyStream(
        input: InputStream,
        write: (ByteArray, Int, Int) -> Unit,
        checkStopped: () -> Unit,
    ) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            checkStopped()
            val count = input.read(buffer)
            if (count < 0) return
            write(buffer, 0, count)
        }
    }
}
