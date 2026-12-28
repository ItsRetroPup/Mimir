package pup.app.mimir.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class OutputChecksTest {
    private val rom = ByteArray(200_000) { (it % 251).toByte() }
    private val digest = OutputChecks.digest(rom.inputStream())

    @Test
    fun acceptsAZipOnlyWhenItHoldsTheSameRom() {
        val zip = ByteArrayOutputStream().also { RomArchiveWriter.writeZip(rom.inputStream(), it, "Game.gba") {} }.toByteArray()
        assertTrue(OutputChecks.zipHolds(zip.inputStream(), "Game.gba", digest))
        assertFalse(OutputChecks.zipHolds(zip.inputStream(), "Other.gba", digest))
        assertFalse(OutputChecks.zipHolds(zip.inputStream(), "Game.gba", OutputChecks.digest(byteArrayOf(1).inputStream())))
    }

    @Test
    fun acceptsA7zOnlyWhenItHoldsTheSameRom() {
        val file = File.createTempFile("mimir-test", ".7z")
        try {
            RomArchiveWriter.writeSevenZip(rom.inputStream(), file, "Game.gba") {}
            assertTrue(OutputChecks.sevenZipHolds(file, "Game.gba", digest))
            assertFalse(OutputChecks.sevenZipHolds(file, "Game.gba", OutputChecks.digest(byteArrayOf(1).inputStream())))
        } finally {
            file.delete()
        }
    }

    @Test
    fun findsTheDigestInDolphinToolOutput() {
        assertEquals("a".repeat(40), OutputChecks.sha1In("Warning: something\n${"A".repeat(40)}\n"))
        assertNull(OutputChecks.sha1In("Unable to open disc image"))
    }

    @Test
    fun aConverterThatReportsAnErrorFailsTheJob() {
        val folder = File(System.getProperty("java.io.tmpdir")!!)
        assertEquals("ok", runConverterProcess(listOf("sh", "-c", "echo ok"), folder, "failed").trim())
        val error = assertThrows(IllegalArgumentException::class.java) {
            runConverterProcess(listOf("sh", "-c", "echo broken; exit 3"), folder, "failed")
        }
        assertTrue(error.message!!.contains("broken"))
    }
}
