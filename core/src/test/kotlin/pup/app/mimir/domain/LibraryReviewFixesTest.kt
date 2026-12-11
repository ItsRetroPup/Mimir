package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Tests for the fixes from the December library review. */
class LibraryReviewFixesTest {
    private fun verified(path: String, game: String) = DatCheckRow(path, DatStatus.Verified, game, "PS1", "")

    @Test fun discsOfOneGameAreNotCopiesOfEachOther() {
        val rows = listOf(verified("d1.bin", "Big Game (USA) (Disc 1)"), verified("d2.bin", "Big Game (USA) (Disc 2)"))
        assertTrue(OneGameOneRom.choose(rows).all { it.keep })
    }

    @Test fun sameDiscInTwoRegionsIsStillOneTitle() {
        val rows = listOf(verified("us.bin", "Big Game (USA) (Disc 1)"), verified("eu.bin", "Big Game (Europe) (Disc 1)"))
        assertEquals(1, OneGameOneRom.choose(rows).count { it.keep })
    }

    @Test fun missingDiscShowsAsAMissingTitle() {
        val dat = DatCatalogue("PS1", "", "", listOf(
            DatGame("Big Game (USA) (Disc 1)", listOf(DatRom("a.bin", 1, "", "", "a"))),
            DatGame("Big Game (USA) (Disc 2)", listOf(DatRom("b.bin", 1, "", "", "b"))),
        ))
        val c = DatCompleteness.compute(listOf(dat), listOf(verified("d1.bin", "Big Game (USA) (Disc 1)"))).single()
        assertEquals(listOf("Big Game (Disc 2)"), c.missingTitles)
    }

    @Test fun headerSizesAreRecognised() {
        val nes = "NES\u001A".toByteArray() + ByteArray(124)
        assertEquals(16, RomHeaders.headerSize(nes, 16 + 40960))
        assertEquals(512, RomHeaders.headerSize(ByteArray(128), 512 * 1024 + 512L))
        assertEquals(0, RomHeaders.headerSize(ByteArray(128), 512 * 1024L))
    }

    @Test fun headeredNesRomMatchesAHeaderlessDat() {
        val game = ByteArray(40960) { (it % 251).toByte() }
        val file = Files.createTempFile("rom", ".nes")
        Files.write(file, "NES\u001A".toByteArray() + ByteArray(12) + game)
        val clean = game.inputStream().use { RomFingerprint.read(it) }
        val dat = DatCatalogue("NES", "", "", listOf(DatGame("Test (USA)", listOf(DatRom("Test (USA).nes", clean.size, "", "", clean.sha1)))))
        val whole = Files.newInputStream(file).use { RomFingerprint.read(it) }
        val row = HashRow("Test.nes", whole.size, whole.crc, whole.md5, whole.sha1, whole.sha256)
        val result = DatCheck.check(listOf(row), listOf(dat)) { RomHeaders.headerlessFingerprint(file) }.single()
        assertEquals(DatStatus.Verified, result.status)
        assertEquals("Test (USA)", result.gameName)
    }

    @Test fun containersCanBeListedWithoutBeingHashed() {
        assertFalse(DatCheck.needsHash("Game.chd")); assertFalse(DatCheck.needsHash("Game.cue")); assertFalse(DatCheck.needsHash("notes.txt"))
        assertTrue(DatCheck.needsHash("Game.gba")); assertTrue(DatCheck.needsHash("Game.bin"))
        val result = DatCheck.check(emptyList(), emptyList(), listOf("psx/Game.chd")).single()
        assertEquals(DatStatus.CannotCheck, result.status)
    }

    @Test fun hashReportCanSkipFiles() {
        val root = Files.createTempDirectory("hash-skip")
        Files.writeString(root.resolve("a.gba"), "a"); Files.writeString(root.resolve("b.chd"), "b")
        val skipped = mutableListOf<String>()
        val report = HashReport.scan(root, HashCache(null), StopToken(), include = DatCheck::needsHash, skipped = skipped)
        assertEquals(listOf("a.gba"), report.files.map { it.path })
        assertEquals(listOf("b.chd"), skipped)
    }

    @Test fun utf8TextIsReadAsUtf8AndOtherBytesAsLatin1() {
        assertEquals("FILE \"Pokémon.bin\"", TextFiles.decode("FILE \"Pokémon.bin\"".toByteArray(Charsets.UTF_8)))
        assertEquals("Pokémon", TextFiles.decode("Pokémon".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("x", TextFiles.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 'x'.code.toByte())))
    }
}
