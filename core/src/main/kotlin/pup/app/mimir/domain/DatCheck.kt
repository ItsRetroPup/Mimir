package pup.app.mimir.domain

enum class DatStatus(val label: String) {
    Verified("Verified"),
    NotInDat("Not in your DATs"),
    CannotCheck("Can't check yet"),
}

/** One file's result. [gameName] and [system] are filled in only when the file was verified. */
data class DatCheckRow(val path: String, val status: DatStatus, val gameName: String?, val system: String?, val note: String, val size: Long = 0)

/**
 * Compares the hashes of the files in a folder with the DATs the user imported. A DAT lists the exact
 * bytes of every known good dump, so a match means the file is identical to the official release,
 * whatever it is called. Nothing here touches the files: it only compares numbers.
 */
object DatCheck {
    /** Compressed or packed formats: their hash is of the container, not of the ROM inside, so a DAT can't match them. */
    private val containers = setOf("chd", "rvz", "gcz", "wia", "wbfs", "cso", "zso", "dax", "nsz", "xcz", "zcci", "zip", "7z", "rar", "gz", "cia", "pbp")
    /** Files that describe a disc and are not a game on their own. */
    private val descriptors = setOf("cue", "gdi", "m3u", "ccd", "mds")
    /** Could be the only file of a game, or just one track of a multi-track disc. */
    private val maybeTrack = setOf("bin", "img", "raw")
    /** Not games at all (notes, pictures, saves, lists). They are left out of the results. */
    private val ignored = setOf("txt", "nfo", "jpg", "jpeg", "png", "gif", "xml", "dat", "json", "sav", "srm", "state", "sfv", "md5", "sha1", "db", "ini", "log", "pdf", "html", "csv", "sub", "ds_store")

    /** True for files worth hashing: game files we can actually compare. Containers, disc descriptors and notes are skipped. */
    fun needsHash(fileName: String): Boolean {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return !fileName.startsWith(".") && extension !in ignored && extension !in containers && extension !in descriptors
    }

    /**
     * [unhashed] are files that were deliberately not hashed (see [needsHash]); they are listed as "can't check yet".
     * [headerless] gives a file's fingerprint without its header (or null), for dumps such as headered NES ROMs.
     */
    fun check(rows: List<HashRow>, catalogues: List<DatCatalogue>, unhashed: List<String> = emptyList(), headerless: (String) -> RomFingerprint? = { null }): List<DatCheckRow> {
        val matcher = DatMatcher(catalogues)
        val skipped = unhashed.map { HashRow(it, 0, "", "", "", "") }
        return (rows + skipped).mapNotNull { row -> checkOne(row, matcher, headerless)?.copy(size = row.size) }.sortedBy { it.path.lowercase() }
    }

    private fun checkOne(row: HashRow, matcher: DatMatcher, headerless: (String) -> RomFingerprint?): DatCheckRow? {
        val name = row.path.substringAfterLast('/')
        val extension = name.substringAfterLast('.', "").lowercase()
        return when {
            name.startsWith(".") || extension in ignored -> null
            extension in containers -> DatCheckRow(row.path, DatStatus.CannotCheck, null, null, "Compressed files need to be unpacked to be checked. That comes in a later update.")
            extension in descriptors -> DatCheckRow(row.path, DatStatus.CannotCheck, null, null, "A disc description. Whole-disc checks come in a later update.")
            else -> {
                val fingerprint = RomFingerprint(row.size, row.crc32, row.md5, row.sha1, row.sha256)
                fun matchOf(print: RomFingerprint) = matcher.match(LibraryGame(row.path, listOf(row.path), listOf(LibraryContent(row.path, print))))
                val match = matchOf(fingerprint)
                val withoutHeader = if (match.matched == null) runCatching { headerless(row.path) }.getOrNull()?.let(::matchOf)?.takeIf { it.matched != null } else null
                when {
                    match.matched != null -> DatCheckRow(row.path, DatStatus.Verified, match.matched.name, match.catalogue?.system, "Matches the official release.")
                    withoutHeader != null -> DatCheckRow(row.path, DatStatus.Verified, withoutHeader.matched!!.name, withoutHeader.catalogue?.system, "Matches the official release once its header is ignored (the header is normal for this kind of dump).")
                    match.reason == "Ambiguous DAT match" -> DatCheckRow(row.path, DatStatus.CannotCheck, null, null, "Matches more than one game in your DATs.")
                    extension in maybeTrack -> DatCheckRow(row.path, DatStatus.CannotCheck, null, null, "May be one track of a multi-track disc. Whole-disc checks come in a later update.")
                    else -> DatCheckRow(row.path, DatStatus.NotInDat, null, null, "No game in your DATs has these exact bytes. It may be modified, damaged, or from a system you have no DAT for.")
                }
            }
        }
    }

    fun counts(results: List<DatCheckRow>): Map<DatStatus, Int> = DatStatus.entries.associateWith { status -> results.count { it.status == status } }
}
