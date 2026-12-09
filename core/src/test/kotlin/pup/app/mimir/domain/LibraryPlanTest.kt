package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class LibraryPlanTest {
    private fun entry(path: String, size: Long = 100) = LibraryKinds.describe(path, size)!!

    @Test fun looseCartridgeGamesGetAConsoleFolderSuggestion() {
        val plan = LibraryPlan.build(listOf(entry("Zelda.gba"), entry("Mario.smc"), entry("Sonic.md"), entry("Kirby.gba")))
        assertEquals(listOf("gba", "megadrive", "snes"), plan.suggestions.map { it.folder })
        assertEquals(listOf("Kirby", "Zelda"), plan.suggestions.first().games.map { it.name.substringBeforeLast('.') })
        assertTrue(plan.unsorted.isEmpty())
    }

    @Test fun looseDiscImagesStayUnsortedBecauseTheConsoleIsUnknown() {
        val plan = LibraryPlan.build(listOf(entry("Game.iso"), entry("Other.chd")))
        assertTrue(plan.suggestions.isEmpty())
        assertEquals(2, plan.unsorted.size)
    }

    @Test fun gamesAlreadyInAFolderAreNotSuggestedForMoving() {
        val plan = LibraryPlan.build(listOf(entry("gba/Zelda.gba")))
        assertTrue(plan.suggestions.isEmpty())
        assertTrue(plan.unsorted.isEmpty())
    }

    @Test fun systemsAreSummarisedBiggestFirst() {
        val plan = LibraryPlan.build(listOf(entry("gba/A.gba", 10), entry("gba/B.gba", 20), entry("snes/C.sfc", 500)))
        assertEquals(listOf("snes", "gba"), plan.systems.map { it.system.lowercase() }.map { if ("super" in it || "snes" in it) "snes" else "gba" })
        assertEquals(2, plan.systems.first { it.bytes == 30L }.games)
    }

    @Test fun conversionOpportunitiesSkipCompressedGames() {
        val plan = LibraryPlan.build(listOf(entry("psx/A.iso", 700), entry("psx/B.chd", 300), entry("psx/C.iso", 800)))
        val chd = plan.opportunities.single()
        assertEquals(DesktopTool.Chd, chd.tool)
        assertEquals(1500L, chd.bytes)
    }
}
