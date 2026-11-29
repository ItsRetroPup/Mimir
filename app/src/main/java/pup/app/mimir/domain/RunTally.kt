package pup.app.mimir.domain

/**
 * Turns a run's running totals into what is new since the last call, so the stats can be saved
 * after every finished game instead of once at the end. If the app dies mid-run, the games that
 * already finished stay counted.
 */
class RunTally {
    private var games = 0
    private var spaceSavedBytes = 0L

    /** Takes the totals so far in this run and returns the games and bytes added since the last call. */
    fun advance(gamesSoFar: Int, spaceSavedSoFar: Long): ToolUsage {
        val added = ToolUsage(gamesSoFar - games, spaceSavedSoFar - spaceSavedBytes)
        games = gamesSoFar
        spaceSavedBytes = spaceSavedSoFar
        return added
    }
}
