package pup.app.mimir.domain

/**
 * The shared planner only keeps an archive's extension for zip, chd and rvz. A single-game 7z would be
 * renamed to the ROM's inner file name (say "Game.gb"), which is no longer a 7z. This puts it back.
 */
internal object ArchiveNaming {
    fun rename(match: LibraryMatch, sort: Boolean, esDe: Boolean): LibraryRename? {
        val plan = LibraryNaming.rename(match, sort, esDe) ?: return null
        val game = match.game
        val entry = match.matched
        if (entry == null || game.files.size != 1 || !game.path.endsWith(".7z", ignoreCase = true)) return plan
        val target = plan.moves[game.path] ?: return plan
        if (target.endsWith(".7z", ignoreCase = true)) return plan
        val fixed = RelativePaths.join(RelativePaths.parentOf(target), LibraryNaming.safeName("${entry.name}.7z"))
        val moves = plan.moves + (game.path to fixed)
        return plan.copy(moves = moves.filter { it.key != it.value }).takeIf { it.moves.isNotEmpty() }
    }
}
