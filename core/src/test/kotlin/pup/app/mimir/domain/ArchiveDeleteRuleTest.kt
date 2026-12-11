package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class ArchiveDeleteRuleTest {
    private fun e(name: String) = ArchiveInputs.Entry(name, 10)
    private val disc = setOf("iso", "cue", "gdi", "chd")

    @Test fun aLoneImageMayBeDeleted() = assertTrue(ArchiveInputs.holdsOnlyTheGame(listOf(e("Game.iso")), disc))

    @Test fun aSheetWithItsTracksMayBeDeleted() =
        assertTrue(ArchiveInputs.holdsOnlyTheGame(listOf(e("Game.cue"), e("Game (Track 1).bin"), e("Game (Track 2).bin")), disc))

    @Test fun anImageWithACoverIsKept() = assertFalse(ArchiveInputs.holdsOnlyTheGame(listOf(e("Game.iso"), e("cover.jpg")), disc))

    @Test fun aSheetWithANoteIsKept() = assertFalse(ArchiveInputs.holdsOnlyTheGame(listOf(e("Game.cue"), e("Game.bin"), e("readme.txt")), disc))

    @Test fun anImageWithALooseBinIsKept() = assertFalse(ArchiveInputs.holdsOnlyTheGame(listOf(e("Game.iso"), e("other.bin")), disc))

    @Test fun twoGamesAreKept() = assertFalse(ArchiveInputs.holdsOnlyTheGame(listOf(e("A.iso"), e("B.iso")), disc))
}
