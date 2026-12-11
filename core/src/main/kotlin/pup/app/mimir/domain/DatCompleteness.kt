package pup.app.mimir.domain

/**
 * How much of one DAT you own. Only single-file games can be checked today, so games made of several files
 * (most discs) are counted in [uncheckable] and left out of [have] and [missing].
 */
data class CatalogueCompleteness(
    val system: String,
    val version: String,
    val totalGames: Int,
    val uncheckable: Int,
    val have: Int,
    /** Every release in the DAT that you don't have, e.g. "Game (Europe)". */
    val missing: List<String>,
    /** Titles of which you have no release at all. If you own the USA version, the Europe version doesn't count as a missing title. */
    val missingTitles: List<String>,
) {
    val checkable: Int get() = totalGames - uncheckable
    val percentHave: Int get() = if (checkable == 0) 0 else (have * 100) / checkable
}

object DatCompleteness {
    fun compute(catalogues: List<DatCatalogue>, results: List<DatCheckRow>): List<CatalogueCompleteness> {
        val owned = results.filter { it.status == DatStatus.Verified && it.gameName != null }
        return catalogues.map { catalogue ->
            val ownedNames = owned.filter { it.system == catalogue.system }.map { it.gameName!! }.toSet()
            val ownedTitles = ownedNames.map { ReleaseNames.parse(it).key }.toSet()
            val checkable = catalogue.games.filter { it.roms.size == 1 }
            val missing = checkable.filter { it.name !in ownedNames }.map { it.name }.sortedBy { it.lowercase() }
            val missingTitles = missing.map { ReleaseNames.parse(it) }.filter { it.key !in ownedTitles }.distinctBy { it.key }.map { it.displayTitle }.sortedBy { it.lowercase() }
            CatalogueCompleteness(catalogue.system, catalogue.version, catalogue.games.size, catalogue.games.size - checkable.size, checkable.size - missing.size, missing, missingTitles)
        }
    }
}
