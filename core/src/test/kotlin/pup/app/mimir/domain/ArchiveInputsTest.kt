package pup.app.mimir.domain

import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveInputsTest {
    @get:Rule val temp = TemporaryFolder()
    private fun dir(): Path = temp.newFolder().toPath()

    private fun zip(root: Path, name: String, files: Map<String, ByteArray>): Path {
        val path = root.resolve(name)
        ZipOutputStream(Files.newOutputStream(path)).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return path
    }
    private fun sevenZip(root: Path, name: String, files: Map<String, ByteArray>): Path {
        val path = root.resolve(name)
        SevenZOutputFile(path.toFile()).use { z ->
            files.forEach { (n, b) ->
                val source = Files.write(root.resolve("src-" + n.replace('/', '_')), b)
                z.putArchiveEntry(z.createArchiveEntry(source.toFile(), n)); z.write(b); z.closeArchiveEntry()
            }
        }
        return path
    }
    private val data = ByteArray(5000) { (it % 200).toByte() }

    @Test fun listsAndUnpacksZipAndSevenZip() {
        val root = dir()
        for (archive in listOf(zip(root, "a.zip", mapOf("Game.iso" to data, "readme.txt" to byteArrayOf(1))), sevenZip(root, "a.7z", mapOf("Game.iso" to data, "readme.txt" to byteArrayOf(1))))) {
            val entries = ArchiveInputs.list(archive)
            assertEquals(setOf("Game.iso", "readme.txt"), entries.map { it.name }.toSet())
            val primary = ArchiveInputs.primary(entries, setOf("iso"))!!
            val out = ArchiveInputs.unpack(archive, root.resolve("out-" + archive.fileName), primary.name, 1_000_000, StopToken()) { _, _ -> }
            assertArrayEquals(data, Files.readAllBytes(out))
        }
    }

    @Test fun aSheetBeatsABareImageAndAmbiguityIsRefused() {
        val cueAndBin = listOf(ArchiveInputs.Entry("G.cue", 10), ArchiveInputs.Entry("G.bin", 100), ArchiveInputs.Entry("G.iso", 100))
        assertEquals("G.cue", ArchiveInputs.primary(cueAndBin, setOf("cue", "iso"))!!.name)
        assertThrows(IllegalArgumentException::class.java) { ArchiveInputs.primary(listOf(ArchiveInputs.Entry("a.iso", 1), ArchiveInputs.Entry("b.iso", 1)), setOf("iso")) }
        assertNull(ArchiveInputs.primary(listOf(ArchiveInputs.Entry("a.gba", 1)), setOf("iso")))
    }

    @Test fun unpacksAWholeCueSetKeepingNames() {
        val root = dir()
        val archive = zip(root, "set.zip", mapOf("G.cue" to "FILE \"G.bin\" BINARY\n".toByteArray(), "G.bin" to data))
        val cue = ArchiveInputs.unpack(archive, root.resolve("out"), "G.cue", 1_000_000, StopToken()) { _, _ -> }
        assertTrue(Files.isRegularFile(cue.resolveSibling("G.bin")))
    }

    @Test fun refusesEntriesThatEscapeTheFolder() {
        val root = dir()
        val evil = zip(root, "evil.zip", mapOf("../escape.iso" to data))
        assertThrows(IllegalArgumentException::class.java) { ArchiveInputs.unpack(evil, root.resolve("out"), "escape.iso", 1_000_000, StopToken()) { _, _ -> } }
        assertTrue(!Files.exists(root.resolve("escape.iso")))
    }

    @Test fun stopsWhenAnArchiveUnpacksBiggerThanPromised() {
        val root = dir()
        val archive = zip(root, "big.zip", mapOf("Game.iso" to data))
        assertThrows(IllegalArgumentException::class.java) { ArchiveInputs.unpack(archive, root.resolve("out"), "Game.iso", 100, StopToken()) { _, _ -> } }
    }
}
