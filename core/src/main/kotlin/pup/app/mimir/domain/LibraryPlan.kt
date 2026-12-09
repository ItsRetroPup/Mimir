package pup.app.mimir.domain

/** How the games of one system folder add up. "Convertible" means a tool could shrink them. */
data class SystemSummary(val system: String, val games: Int, val bytes: Long, val convertibleGames: Int, val convertibleBytes: Long)

/** Games sitting loose at the top of the ROM folder that clearly belong to one console, and the folder they would go in. */
data class FolderSuggestion(val folder: String, val games: List<LibraryEntry>)

/** Games that one tool could shrink. No saving is promised here: use "Estimate savings" in the tool for a real figure. */
data class ConversionOpportunity(val tool: DesktopTool, val games: List<LibraryEntry>) {
    val bytes: Long get() = games.sumOf { it.sizeBytes }
}

/**
 * A read-only plan for a library: what is where, what could be tidied into console folders, and what could be
 * converted. It only looks at the Library list. Nothing is moved or changed by building or showing it.
 */
data class LibraryPlan(
    val systems: List<SystemSummary>,
    val suggestions: List<FolderSuggestion>,
    /** Loose top-level games whose console can't be told from the file type (an ISO or CHD, for example). */
    val unsorted: List<LibraryEntry>,
    val opportunities: List<ConversionOpportunity>,
) {
    companion object {
        /** Cartridge-style file types that belong to exactly one console. Disc images are left out on purpose: one ISO could be many systems. */
        private val consoleByExtension = mapOf(
            "gb" to "gb", "gbc" to "gbc", "gba" to "gba", "nes" to "nes", "fds" to "fds",
            "sfc" to "snes", "smc" to "snes", "n64" to "n64", "z64" to "n64", "v64" to "n64",
            "nds" to "nds", "3ds" to "n3ds", "cci" to "n3ds", "md" to "megadrive", "smd" to "megadrive", "gen" to "megadrive",
            "sms" to "mastersystem", "gg" to "gamegear", "nsp" to "switch", "xci" to "switch",
        )

        fun consoleFolderFor(extension: String): String? = consoleByExtension[extension.lowercase()]

        fun build(entries: List<LibraryEntry>): LibraryPlan {
            val systems = entries.groupBy { it.system }.map { (system, games) ->
                val convertible = games.filter { it.suggestedTool != null }
                SystemSummary(system, games.size, games.sumOf { it.sizeBytes }, convertible.size, convertible.sumOf { it.sizeBytes })
            }.sortedWith(compareByDescending<SystemSummary> { it.bytes }.thenBy { it.system.lowercase() })
            val loose = entries.filter { it.system == "Top level" }
            val guessed = loose.groupBy { consoleFolderFor(it.format) }
            val suggestions = guessed.filterKeys { it != null }.map { (folder, games) -> FolderSuggestion(folder!!, games.sortedBy { it.name.lowercase() }) }.sortedBy { it.folder }
            val opportunities = LibrarySelection.byTool(entries).map { (tool, games) -> ConversionOpportunity(tool, games) }
            return LibraryPlan(systems, suggestions, guessed[null].orEmpty().sortedBy { it.name.lowercase() }, opportunities)
        }
    }
}
