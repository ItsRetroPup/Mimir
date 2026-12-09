package pup.app.mimir.domain

/** Files with exactly the same bytes. [paths] are sorted, and the first is the suggested one to keep. */
data class FileDuplicateGroup(val size: Long, val sha256: String, val paths: List<String>) {
    /** Space you would get back by keeping one copy. */
    val wastedBytes: Long get() = size * (paths.size - 1)
}

/**
 * Finds identical files from a hash report. Two files count as the same only when their size and SHA-256 both
 * agree, so a name or a date never makes two different files look alike. This only reports: nothing is deleted.
 */
object DuplicateFinder {
    fun find(rows: List<HashRow>): List<FileDuplicateGroup> =
        rows.filter { it.size > 0 }
            .groupBy { it.size to it.sha256.lowercase() }
            .filterValues { it.size > 1 }
            .map { (key, files) ->
                // Keep the shortest path first (usually the one that isn't in a "copy" or "old" folder), then alphabetical.
                FileDuplicateGroup(key.first, key.second, files.map { it.path }.sortedWith(compareBy<String> { it.length }.thenBy { it.lowercase() }))
            }
            .sortedWith(compareByDescending<FileDuplicateGroup> { it.wastedBytes }.thenBy { it.paths.first().lowercase() })
}
