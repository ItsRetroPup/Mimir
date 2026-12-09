package pup.app.mimir.domain

/** A duplicate is a complete disc/ROM with the same ordered SHA-256 content. */
data class DuplicateGroup(val key: String, val games: List<LibraryGame>)
object DuplicateDetector {
    fun groups(games: List<LibraryGame>): List<DuplicateGroup> = games
        .filter { it.warning == null && it.contents.isNotEmpty() && it.contents.all { content -> content.hash.sha256.isNotBlank() } }
        .groupBy { game ->
            val disc = RomScanner.parseDisc(game.path.substringAfterLast('/'))?.discNumber
            "${disc ?: "single"}|" + game.contents.joinToString("|") { "${it.hash.size}:${it.hash.sha256}" }
        }
        .filterValues { it.size > 1 }
        .map { (key, group) -> DuplicateGroup(key, group.sortedBy { it.path.lowercase() }) }
        .sortedBy { it.games.first().path.lowercase() }

    fun replacements(groups: List<DuplicateGroup>, keepers: Map<String, String>, selected: Set<String>): Map<String, String> {
        val replacements = linkedMapOf<String, String>()
        groups.forEach { group ->
            val extras = group.games.filter { it.path in selected }
            if (extras.isNotEmpty()) {
                val keeper = requireNotNull(keepers[group.key]) { "Choose a keeper for every selected group." }
                require(group.games.any { it.path == keeper } && keeper !in selected) { "The keeper cannot be removed." }
                extras.forEach { replacements[it.path] = keeper }
            }
        }
        require(replacements.keys == selected) { "Some selected files are no longer confirmed duplicates. Scan again." }
        return replacements
    }
}
