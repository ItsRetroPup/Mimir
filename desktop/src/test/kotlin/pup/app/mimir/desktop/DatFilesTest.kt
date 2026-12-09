package pup.app.mimir.desktop

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class DatFilesTest {
    private val dat = """<?xml version="1.0"?><datafile><header><name>Test System</name><version>1</version></header><game name="G"><rom name="g.bin" size="5" sha1="aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d"/></game></datafile>"""

    @Test fun importCopiesAValidDatAndLoadsItBack() {
        val temp = Files.createTempDirectory("dat-test")
        val source = temp.resolve("No-Intro Test.dat"); Files.writeString(source, dat)
        val store = temp.resolve("dats")
        assertEquals("Test System", DatFiles.import(store, source).system)
        assertEquals(listOf("Test System"), DatFiles.load(store).map { it.catalogue.system })
        assertTrue(Files.exists(source))
    }

    @Test fun aNonDatFileIsRefusedAndNothingIsCopied() {
        val temp = Files.createTempDirectory("dat-test")
        val source = temp.resolve("notes.dat"); Files.writeString(source, "just some text")
        val store = temp.resolve("dats")
        assertThrows(Exception::class.java) { DatFiles.import(store, source) }
        assertTrue(DatFiles.load(store).isEmpty())
    }
}
