package pup.app.mimir.domain

/** Reads which track files a CUE or GDI sheet needs. Both apps use it, so they agree on what belongs to a disc. */
object DiscDescriptors {
    private val cueFile = Regex("""(?i)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+\S+""")
    private val gdiTrack = Regex("""^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+))\s+\d+\s*$""")

    fun isDescriptor(fileName: String): Boolean = fileName.substringAfterLast('.', "").lowercase() in setOf("cue", "gdi")

    /** The track names exactly as the sheet writes them. Fails if a GDI line makes no sense. */
    fun trackNames(fileName: String, text: String): List<String> {
        val lines = text.lines()
        fun MatchResult.name() = groupValues[1].ifEmpty { groupValues[2] }
        return if (fileName.endsWith(".cue", ignoreCase = true)) {
            lines.mapNotNull { cueFile.find(it)?.name() }
        } else {
            lines.drop(1).filter { it.isNotBlank() }.map { requireNotNull(gdiTrack.find(it)) { "Malformed GDI descriptor." }.name() }
        }
    }
}
