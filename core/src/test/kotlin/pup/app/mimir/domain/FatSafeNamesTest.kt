package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class FatSafeNamesTest {
    @Test fun fineNamesAreUntouched() {
        assertEquals("Game (USA) [!].gba", FatSafeNames.fix("Game (USA) [!].gba"))
        assertEquals("Café - Édition.gba", FatSafeNames.fix("Café - Édition.gba"))
    }

    @Test fun forbiddenCharactersAreReplacedOrRemoved() {
        assertEquals("Zelda - Link's Awakening.gb", FatSafeNames.fix("Zelda: Link's Awakening.gb"))
        assertEquals("What.gb", FatSafeNames.fix("What?.gb"))
        assertEquals("AB.gb", FatSafeNames.fix("A*B.gb"))
        assertEquals("The 'Best'.gb", FatSafeNames.fix("The \"Best\".gb"))
    }

    @Test fun trailingDotsAndSpacesGoAway() {
        assertEquals("Game.gb", FatSafeNames.fix("Game .gb"))
        assertEquals("Game", FatSafeNames.fix("Game."))
    }

    @Test fun reservedWindowsNamesGetAPrefix() {
        assertEquals("_CON.gba", FatSafeNames.fix("CON.gba"))
        assertEquals("_nul.gba", FatSafeNames.fix("nul.gba"))
        assertEquals("CONSOLE.gba", FatSafeNames.fix("CONSOLE.gba"))
    }

    @Test fun tooLongNamesAreShortenedKeepingTheExtension() {
        val fixed = FatSafeNames.fix("a".repeat(300) + ".gba")
        assertEquals(255, fixed.length); assertTrue(fixed.endsWith(".gba"))
    }

    @Test fun planRenamesOnlyFilesThatNeedIt() {
        val plan = FatSafeNames.plan(listOf("gba/Zelda: Minish.gba", "gba/Fine.gba"))
        assertEquals(listOf(PlannedRename("gba/Zelda: Minish.gba", "gba/Zelda - Minish.gba")), plan.renames)
        assertEquals(1, plan.alreadyCorrect)
    }

    @Test fun planSkipsWhenTheSafeNameIsTaken() {
        val plan = FatSafeNames.plan(listOf("a/Game?.gb", "a/Game.gb"))
        assertTrue(plan.renames.isEmpty()); assertEquals(1, plan.skipped.size)
    }

    @Test fun badFolderNamesAreReportedNotRenamed() {
        val plan = FatSafeNames.plan(listOf("Games: Best/ok.gba"))
        assertTrue(plan.renames.isEmpty())
        assertEquals("Games: Best", plan.skipped.single().path)
    }

    @Test fun filesDifferingOnlyByCapitalsAreFlagged() {
        val plan = FatSafeNames.plan(listOf("Game.gba", "game.gba"))
        assertEquals(1, plan.skipped.size)
    }
}
