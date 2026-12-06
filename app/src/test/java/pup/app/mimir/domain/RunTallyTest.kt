package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RunTallyTest {
    @Test
    fun runTallyHandsOutEachGameOnceSoSavingAfterEveryGameAddsUpToTheRun() {
        val tally = RunTally()
        var stats = UsageStats(sinceMillis = 1L)

        // Running totals after each of three games, as the executor reports them.
        listOf(1 to 700L, 2 to 1_500L, 3 to 1_400L).forEach { (games, saved) ->
            val added = tally.advance(games, saved)
            stats = stats.record("AzaharZcci", added.games, added.spaceSavedBytes)
        }

        assertEquals(ToolUsage(games = 3, spaceSavedBytes = 1_400L), stats.usage("AzaharZcci"))
    }

    @Test
    fun runTallyReportsNothingNewWhenTheTotalsHaveNotMoved() {
        val tally = RunTally()
        tally.advance(2, 500L)

        assertEquals(ToolUsage(), tally.advance(2, 500L))
    }
}
