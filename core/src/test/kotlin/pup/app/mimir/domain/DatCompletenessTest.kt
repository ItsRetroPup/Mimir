package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class DatCompletenessTest {
    private fun game(name: String, roms: Int = 1) = DatGame(name, List(roms) { DatRom("$name-$it.rom", 5, "", "", "s$it") })
    private val dat = DatCatalogue("GBA", "1", "t", listOf(game("Alpha (USA)"), game("Alpha (Europe)"), game("Beta (USA)"), game("Disc Game", 2)))
    private fun owned(name: String, system: String = "GBA") = DatCheckRow("$name.gba", DatStatus.Verified, name, system, "")

    @Test fun countsOwnedAndMissingReleases() {
        val c = DatCompleteness.compute(listOf(dat), listOf(owned("Alpha (USA)"))).single()
        assertEquals(4, c.totalGames); assertEquals(1, c.uncheckable); assertEquals(3, c.checkable)
        assertEquals(1, c.have)
        assertEquals(listOf("Alpha (Europe)", "Beta (USA)"), c.missing)
        assertEquals(33, c.percentHave)
    }

    @Test fun anotherRegionOfATitleYouOwnIsNotAMissingTitle() {
        val c = DatCompleteness.compute(listOf(dat), listOf(owned("Alpha (USA)"))).single()
        assertEquals(listOf("Beta"), c.missingTitles)
    }

    @Test fun otherSystemsAndUnverifiedFilesDoNotCount() {
        val rows = listOf(owned("Alpha (USA)", "GB"), DatCheckRow("x.gba", DatStatus.NotInDat, null, null, ""))
        assertEquals(0, DatCompleteness.compute(listOf(dat), rows).single().have)
    }

    @Test fun emptyDatHasNoPercentage() {
        val c = DatCompleteness.compute(listOf(DatCatalogue("X", "", "", listOf(game("Disc", 2)))), emptyList()).single()
        assertEquals(0, c.percentHave); assertEquals(1, c.uncheckable)
    }
}
