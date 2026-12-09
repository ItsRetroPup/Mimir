package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class OneGameOneRomTest {
    private fun verified(path: String, game: String, system: String = "GBA") = DatCheckRow(path, DatStatus.Verified, game, system, "", 10)

    @Test fun readsRegionsRevisionAndKindFromTheName() {
        val info = ReleaseNames.parse("Super Game (USA, Europe) (Rev 2) (Beta)")
        assertEquals("Super Game", info.title)
        assertEquals(listOf("USA", "Europe"), info.regions)
        assertEquals(2, info.revision)
        assertEquals(ReleaseKind.Beta, info.kind)
        assertEquals(1, ReleaseNames.parse("Game (Japan) (Rev A)").revision)
    }

    @Test fun firstRegionInYourOrderWins() {
        val rows = listOf(verified("eu.gba", "Game (Europe)"), verified("us.gba", "Game (USA)"), verified("jp.gba", "Game (Japan)"))
        val keep = OneGameOneRom.choose(rows, listOf("Europe", "USA")).filter { it.keep }
        assertEquals(listOf("eu.gba"), keep.map { it.row.path })
        assertEquals(listOf("jp.gba", "us.gba"), OneGameOneRom.choose(rows, listOf("Europe", "USA")).filter { !it.keep }.map { it.row.path })
    }

    @Test fun higherRevisionBeatsLowerInTheSameRegion() {
        val rows = listOf(verified("a.gba", "Game (USA)"), verified("b.gba", "Game (USA) (Rev 1)"))
        assertEquals("b.gba", OneGameOneRom.choose(rows).single { it.keep }.row.path)
    }

    @Test fun betasOnlyWinWhenNothingElseExists() {
        val rows = listOf(verified("beta.gba", "Game (USA) (Beta)"), verified("jp.gba", "Game (Japan)"))
        assertEquals("jp.gba", OneGameOneRom.choose(rows).single { it.keep }.row.path)
        assertEquals("beta.gba", OneGameOneRom.choose(rows.take(1)).single { it.keep }.row.path)
    }

    @Test fun differentTitlesAndSystemsAreNeverMixed() {
        val rows = listOf(verified("a.gba", "One (USA)"), verified("b.gba", "Two (USA)"), verified("c.gb", "One (USA)", "GB"))
        assertTrue(OneGameOneRom.choose(rows).all { it.keep })
    }

    @Test fun unverifiedFilesAreIgnored() {
        assertTrue(OneGameOneRom.choose(listOf(DatCheckRow("x.gba", DatStatus.NotInDat, null, null, ""))).isEmpty())
    }
}
