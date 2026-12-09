package pup.app.mimir.domain

enum class LibraryState(val label: String) { Compressed("Compressed"), NotCompressed("Not compressed") }

/**
 * One game in the Library list. It is built from a live look at the ROM folder every time and never saved,
 * so the list always matches what is on disk.
 */
data class LibraryEntry(
    /** Path below the scanned folder, with "/" between folders. */
    val path: String,
    val name: String,
    /** The system folder the game sits in (the first folder below the scanned one), or "Top level". */
    val system: String,
    /** Upper-case file type, such as CHD or ISO. */
    val format: String,
    /** For a CUE or GDI this includes its track files, so sizes add up to what the game really takes on disk. */
    val sizeBytes: Long,
    val state: LibraryState,
    /** The tool that could shrink this game, or null if it is already small or no tool fits. */
    val suggestedTool: DesktopTool?,
)

enum class LibrarySort(val label: String) { Name("Name"), System("System"), Format("Format"), Size("Size") }

/** What the search box and drop-downs on the Library screen ask for. */
data class LibraryFilter(
    val query: String = "",
    val system: String? = null,
    val state: LibraryState? = null,
    val sort: LibrarySort = LibrarySort.Name,
    val descending: Boolean = false,
) {
    fun apply(entries: List<LibraryEntry>): List<LibraryEntry> {
        val terms = query.lowercase().split(' ').filter { it.isNotBlank() }
        val matching = entries.filter { e ->
            (system == null || e.system == system) && (state == null || e.state == state) &&
                terms.all { t -> e.path.lowercase().contains(t) || e.format.lowercase() == t }
        }
        val ordered = when (sort) {
            LibrarySort.Name -> matching.sortedBy { it.name.lowercase() }
            LibrarySort.System -> matching.sortedWith(compareBy({ it.system.lowercase() }, { it.name.lowercase() }))
            LibrarySort.Format -> matching.sortedWith(compareBy({ it.format }, { it.name.lowercase() }))
            LibrarySort.Size -> matching.sortedBy { it.sizeBytes }
        }
        return if (descending) ordered.reversed() else ordered
    }
}

/** Groups ticked games by the tool that suits them, for the "send to a tool" buttons. */
object LibrarySelection {
    /** Games with no suggested tool (already compressed, or loose track files) are left out. Order follows the tool list. */
    fun byTool(selected: List<LibraryEntry>): Map<DesktopTool, List<LibraryEntry>> =
        selected.filter { it.suggestedTool != null }.groupBy { it.suggestedTool!! }.toSortedMap(compareBy<DesktopTool> { it.ordinal })
}

object LibraryKinds {
    private val alreadySmall = setOf("chd", "rvz", "zcci", "nsz", "xcz", "zip", "7z")
    private val discImages = setOf("iso", "cue", "gdi")
    private val bareTrackFiles = setOf("bin", "img")
    /** Files that can't be a game on their own: track data, which belongs to its CUE or GDI. */
    val trackExtensions: Set<String> = bareTrackFiles

    fun extensionOf(fileName: String) = fileName.substringAfterLast('.', "").lowercase()

    /** Every extension that counts as a game in the list. */
    val gameExtensions: Set<String> by lazy { alreadySmall + discImages + bareTrackFiles + setOf("3ds", "cci", "nsp", "xci") + RomZipperPlanner.supportedExtensions }

    /**
     * Describes one file, or returns null if it is not a game (a cover image, a save, a text file…).
     * [path] is relative to the scanned folder. [sizeBytes] should already include any track files.
     */
    fun describe(path: String, sizeBytes: Long): LibraryEntry? {
        val name = path.substringAfterLast('/')
        val ext = extensionOf(name)
        if (ext !in gameExtensions || name.startsWith(".")) return null
        val folders = path.split('/').dropLast(1)
        val systemFolder = folders.firstOrNull()
        val system = systemFolder?.let { f -> ChdSystem.entries.firstOrNull { SystemFolders.matches(f, it.folderAliases) }?.displayName ?: f } ?: "Top level"
        val compressed = ext in alreadySmall
        return LibraryEntry(path, name, system, ext.uppercase(), sizeBytes, if (compressed) LibraryState.Compressed else LibraryState.NotCompressed,
            if (compressed) null else suggestedTool(ext, folders))
    }

    private fun suggestedTool(ext: String, folders: List<String>): DesktopTool? = when (ext) {
        "iso", "cue", "gdi" -> when {
            folders.any { f -> SystemFolders.matches(f, DesktopTool.Rvz.converter!!.folderAliases) } -> DesktopTool.Rvz
            folders.any { f -> SystemFolders.matches(f, DesktopTool.Xiso.converter!!.folderAliases) } -> DesktopTool.Xiso
            else -> DesktopTool.Chd
        }
        "3ds", "cci" -> DesktopTool.Zcci
        "nsp", "xci" -> DesktopTool.Nsz
        "bin", "img" -> null   // a loose track file: only worth converting through its CUE
        else -> DesktopTool.Archive
    }
}
