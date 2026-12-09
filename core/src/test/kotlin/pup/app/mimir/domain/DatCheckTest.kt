package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class DatCheckTest {
    private val hello = "hello".byteInputStream().use { RomFingerprint.read(it) }
    private fun row(path: String, hash: RomFingerprint = hello) = HashRow(path, hash.size, hash.crc, hash.md5, hash.sha1, hash.sha256)
    private val dat = DatCatalogue("Nintendo - Game Boy", "1", "test", listOf(DatGame("Hello (USA)", listOf(DatRom("Hello (USA).gb", 5, "", "", hello.sha1)))))

    @Test fun matchesByContentNotByName() {
        val result = DatCheck.check(listOf(row("misnamed.gb")), listOf(dat)).single()
        assertEquals(DatStatus.Verified, result.status)
        assertEquals("Hello (USA)", result.gameName)
        assertEquals("Nintendo - Game Boy", result.system)
    }

    @Test fun differentBytesAreNotInDat() {
        val other = "world".byteInputStream().use { RomFingerprint.read(it) }
        assertEquals(DatStatus.NotInDat, DatCheck.check(listOf(row("hello.gb", other)), listOf(dat)).single().status)
    }

    @Test fun containersAndDescriptorsCannotBeChecked() {
        val results = DatCheck.check(listOf(row("a.chd"), row("b.cue"), row("c.zip")), listOf(dat))
        assertTrue(results.all { it.status == DatStatus.CannotCheck })
    }

    @Test fun unmatchedBinMayBeATrack() {
        assertEquals(DatStatus.CannotCheck, DatCheck.check(listOf(row("track01.bin", RomFingerprint(9, "0", "0", "0", "0"))), listOf(dat)).single().status)
    }

    @Test fun notesAndHiddenFilesAreLeftOut() {
        assertTrue(DatCheck.check(listOf(row("readme.txt"), row(".DS_Store"), row("folder/cover.png")), listOf(dat)).isEmpty())
    }

    @Test fun countsEveryStatus() {
        val results = DatCheck.check(listOf(row("a.gb"), row("a.chd")), listOf(dat))
        assertEquals(1, DatCheck.counts(results)[DatStatus.Verified])
        assertEquals(1, DatCheck.counts(results)[DatStatus.CannotCheck])
        assertEquals(0, DatCheck.counts(results)[DatStatus.NotInDat])
    }
}
