package pup.app.mimir.data

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

class SevenZipReaderTest {
    @get:Rule val folder = TemporaryFolder()

    private fun archive(vararg entries: Pair<String, String>): File = folder.newFile("fixture.7z").also { file ->
        file.delete()
        SevenZOutputFile(file).use { out ->
            entries.forEach { (name, text) ->
                out.putArchiveEntry(SevenZArchiveEntry().apply { this.name = name })
                out.write(text.toByteArray())
                out.closeArchiveEntry()
            }
        }
    }

    private fun read(file: File, checkActive: () -> Unit = {}): Map<String, String> {
        val found = linkedMapOf<String, String>()
        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            SevenZipReader.forEachEntry(channel, checkActive) { name, data -> found[name] = String(data.readBytes()) }
        }
        return found
    }

    @Test fun readsEveryFileInOrder() {
        val file = archive("disc.cue" to "FILE \"a.bin\" BINARY", "a.bin" to "track one", "b.bin" to "track two")
        assertEquals(listOf("disc.cue", "a.bin", "b.bin"), read(file).keys.toList())
        assertEquals("track two", read(file)["b.bin"])
    }

    @Test fun readsASingleRom() {
        assertEquals(mapOf("Game.gb" to "hello"), read(archive("Game.gb" to "hello")))
    }

    @Test fun stopsWhenCancelled() {
        val file = archive("a.bin" to "1", "b.bin" to "2")
        var calls = 0
        assertThrows(OperationStoppedException::class.java) {
            read(file) { if (++calls > 1) throw OperationStoppedException("Stopped.") }
        }
    }

    @Test fun rejectsFilesThatAreNotArchives() {
        val junk = folder.newFile("junk.7z").apply { writeText("this is not a 7z archive at all") }
        assertThrows(java.io.IOException::class.java) { read(junk) }
    }
}
