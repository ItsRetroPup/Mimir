package pup.app.mimir.domain

/**
 * The built-in PS Vita title list: one "title<TAB>app id" pair per line.
 * Lines that are blank or malformed are skipped, so a bad row never hides the rest.
 */
object VitaCatalog {
    fun parse(tsv: String): List<VitaApp> = tsv.lineSequence().mapNotNull { line ->
        val parts = line.split('\t', limit = 2)
        if (parts.size != 2) return@mapNotNull null
        val title = parts[0].trim()
        val id = parts[1].trim()
        if (title.isEmpty() || id.isEmpty()) null else VitaApp(titleId = id, title = title, sourcePath = "shortcut-db")
    }.toList()

    /** Titles or app IDs containing [query] (any case). A blank query matches nothing, so the list starts empty. */
    fun search(apps: List<VitaApp>, query: String, limit: Int = 100): List<VitaApp> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return apps.filter { it.title.lowercase().contains(needle) || it.titleId.lowercase().contains(needle) }.take(limit)
    }

    /**
     * The app ID a shortcut file points at, or null when the file isn't a Vita shortcut in [format].
     * `.psvita` holds just the ID; `.dpt` holds `[vita_game_id]` followed by the ID.
     */
    fun idFromShortcut(format: VitaShortcutFormat, contents: String): String? {
        val text = contents.trim()
        val id = when (format) {
            VitaShortcutFormat.Psvita -> text
            VitaShortcutFormat.Dpt -> Regex("^\\[vita_game_id]\\s*(\\S+)$").matchEntire(text)?.groupValues?.get(1) ?: return null
        }
        return id.takeIf { Regex("[A-Z]{4}[0-9]{5}").matches(it) }
    }
}

object Ps4Shortcuts {
    /** The CUSA ID inside a `.dpt` file, or null if the file isn't a PS4 shortcut. */
    fun idFromShortcut(contents: String): String? =
        Regex("^\\s*\\[ps4_game_id]\\s*(CUSA[0-9]{5})\\s*$").matchEntire(contents)?.groupValues?.get(1)

    /** Titles or CUSA IDs containing [query] (any case). A blank query matches nothing. */
    fun search(titles: List<Ps4Title>, query: String, limit: Int = 100): List<Ps4Title> {
        if (query.isBlank()) return emptyList()
        return titles.filter { it.title.contains(query, true) || it.id.contains(query, true) }.take(limit)
    }
}
