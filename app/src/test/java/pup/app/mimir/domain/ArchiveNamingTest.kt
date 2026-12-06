package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchiveNamingTest {
    private val hash = RomFingerprint(5, "00000000", "m", "sha", "s256")
    private val dat = DatCatalogue("Nintendo - Game Boy", "1", "test", listOf(DatGame("Game (USA)", listOf(DatRom("Game (USA).gb", 5, "", "", "sha")))))
    private fun match(path: String) = LibraryMatch(
        LibraryGame(path, listOf(path), listOf(LibraryContent("Inner.gb", hash))), dat, dat.games.single(), "sha1",
    )

    @Test fun sevenZipKeepsItsExtension() {
        val plan = requireNotNull(ArchiveNaming.rename(match("old/bad.7z"), sort = true, esDe = true))
        assertEquals("gb/Game (USA).7z", plan.moves["old/bad.7z"])
    }

    @Test fun alreadyCorrectNameNeedsNoChange() {
        assertNull(ArchiveNaming.rename(match("gb/Game (USA).7z"), sort = true, esDe = true))
    }

    @Test fun zipIsLeftToTheSharedPlanner() {
        val plan = requireNotNull(ArchiveNaming.rename(match("old/bad.zip"), sort = true, esDe = true))
        assertEquals("gb/Game (USA).zip", plan.moves["old/bad.zip"])
    }
}
