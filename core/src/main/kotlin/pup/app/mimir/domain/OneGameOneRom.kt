package pup.app.mimir.domain

enum class ReleaseKind { Release, Unlicensed, Demo, Beta, Prototype }

/** What a No-Intro or Redump game name says: "Super Game (USA, Europe) (Rev 1)" is the title "Super Game" in two regions, revision 1. */
data class ReleaseInfo(val title: String, val regions: List<String>, val revision: Int, val kind: ReleaseKind, val disc: Int? = null) {
    /** The title plus its disc number, so disc 1 and disc 2 of one game are never treated as copies of each other. */
    val key: String get() = title.lowercase() + (disc?.let { "#disc$it" } ?: "")
    /** The title as shown to people, with the disc number when there is one. */
    val displayTitle: String get() = title + (disc?.let { " (Disc $it)" } ?: "")
}

object ReleaseNames {
    private val knownRegions = setOf(
        "USA", "Europe", "Japan", "World", "Asia", "Australia", "Brazil", "Canada", "China", "France", "Germany", "Greece", "Hong Kong",
        "Italy", "Korea", "Mexico", "Netherlands", "Norway", "Poland", "Portugal", "Russia", "Scandinavia", "Spain", "Sweden", "Taiwan", "UK", "Unknown",
    )

    fun parse(name: String): ReleaseInfo {
        val tags = Regex("\\(([^)]*)\\)").findAll(name).map { it.groupValues[1].trim() }.toList()
        val title = name.substringBefore(" (").trim().ifBlank { name }
        val regions = tags.firstOrNull { tag -> tag.split(',').all { it.trim() in knownRegions } }?.split(',')?.map { it.trim() }.orEmpty()
        val revision = tags.firstNotNullOfOrNull { tag ->
            Regex("^Rev ([0-9A-Za-z.]+)$").matchEntire(tag)?.groupValues?.get(1)?.let { r -> r.toIntOrNull() ?: (r.first().uppercaseChar() - 'A' + 1) }
        } ?: 0
        val kind = when {
            tags.any { it.startsWith("Proto", true) } -> ReleaseKind.Prototype
            tags.any { it.startsWith("Beta", true) } -> ReleaseKind.Beta
            tags.any { it.startsWith("Demo", true) || it.startsWith("Sample", true) || it.startsWith("Kiosk", true) } -> ReleaseKind.Demo
            tags.any { it.startsWith("Unl", true) || it.startsWith("Pirate", true) } -> ReleaseKind.Unlicensed
            else -> ReleaseKind.Release
        }
        val disc = tags.firstNotNullOfOrNull { Regex("^Disc (\\d+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toIntOrNull() }
        return ReleaseInfo(title, regions, revision, kind, disc)
    }
}

/** One verified file with the 1G1R decision for it. [winner] is the file we would keep when this one is an extra. */
data class OneRomChoice(val row: DatCheckRow, val title: String, val keep: Boolean, val winner: String?, val reason: String)

/**
 * "One game, one ROM": when your library holds several releases of the same title (USA, Europe, a revision…),
 * picks the one to keep. The first region in [regionOrder] wins, then the higher revision. Betas, prototypes and demos
 * only win if nothing else exists. This only gives advice: nothing is deleted or moved.
 */
object OneGameOneRom {
    val defaultOrder = listOf("USA", "Europe", "Japan", "World")

    fun parseOrder(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun choose(results: List<DatCheckRow>, regionOrder: List<String> = defaultOrder): List<OneRomChoice> {
        val verified = results.filter { it.status == DatStatus.Verified && it.gameName != null }
        val order = regionOrder.map { it.lowercase() }
        fun rank(info: ReleaseInfo): Int = info.regions.minOfOrNull { r -> order.indexOf(r.lowercase()).let { if (it < 0) order.size else it } } ?: order.size
        return verified.groupBy { (it.system ?: "") to ReleaseNames.parse(it.gameName!!).key }.values.flatMap { group ->
            val ranked = group.map { it to ReleaseNames.parse(it.gameName!!) }
                .sortedWith(compareBy<Pair<DatCheckRow, ReleaseInfo>> { it.second.kind.ordinal }.thenBy { rank(it.second) }.thenByDescending { it.second.revision }.thenBy { it.first.path.lowercase() })
            val best = ranked.first()
            ranked.map { (row, info) ->
                when {
                    row === best.first -> OneRomChoice(row, info.displayTitle, true, null, if (group.size == 1) "Only copy" else "Best copy: ${describe(info)}")
                    row.gameName == best.first.gameName -> OneRomChoice(row, info.displayTitle, false, best.first.path, "Identical copy of the one we keep")
                    else -> OneRomChoice(row, info.displayTitle, false, best.first.path, "${describe(info)} is ranked below ${describe(best.second)}")
                }
            }
        }.sortedBy { it.row.path.lowercase() }
    }

    private fun describe(info: ReleaseInfo) = buildString {
        append(info.regions.joinToString(", ").ifBlank { "unknown region" })
        if (info.revision > 0) append(" rev ${info.revision}")
        if (info.kind != ReleaseKind.Release) append(" ${info.kind.name.lowercase()}")
    }
}
