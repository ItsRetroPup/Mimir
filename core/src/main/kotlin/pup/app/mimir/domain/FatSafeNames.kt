package pup.app.mimir.domain

/**
 * Finds file names that an SD card formatted as FAT32 or exFAT can't store, or that Windows would mangle, and
 * suggests a safe name. Only file names are changed (never folders), a file never leaves its folder, and a fix that
 * would land on a taken name is skipped rather than forced.
 */
object FatSafeNames {
    private val reserved = setOf("CON", "PRN", "AUX", "NUL") + (1..9).map { "COM$it" } + (1..9).map { "LPT$it" }
    private const val MAX_NAME = 255

    /** True if every part of this folder path is a name FAT can hold. Used to point out folders we can't fix automatically. */
    fun isSafe(name: String): Boolean = fix(name) == name

    /** The safe version of one file or folder name. Returns the name itself if it is already fine. */
    fun fix(name: String): String {
        val dot = name.lastIndexOf('.')
        val hasExtension = dot > 0 && dot < name.length - 1
        var base = if (hasExtension) name.substring(0, dot) else name
        var extension = if (hasExtension) name.substring(dot) else ""
        fun clean(text: String) = text
            .replace(":", " -").replace("\"", "'")
            .replace(Regex("[*?<>|\\\\/]"), "").replace(Regex("\\p{Cntrl}"), "")
        base = clean(base); extension = clean(extension)
        if (base != if (hasExtension) name.substring(0, dot) else name) base = base.replace(Regex("\\s{2,}"), " ")
        base = base.trimEnd(' ', '.').trimStart(' ')
        if (base.isEmpty()) base = "_"
        if (base.uppercase() in reserved) base = "_$base"
        extension = extension.trimEnd(' ', '.')
        if (base.length + extension.length > MAX_NAME) base = base.take(MAX_NAME - extension.length).trimEnd(' ', '.')
        return base + extension
    }

    fun plan(paths: Collection<String>): RenamePlan {
        val taken = paths.map { it.lowercase() }.toMutableSet()
        val renames = mutableListOf<PlannedRename>()
        val skipped = mutableListOf<SkippedRename>()
        var fine = 0
        val seenFolders = mutableSetOf<String>()
        paths.sortedBy { it.lowercase() }.forEach { path ->
            val folders = path.split('/').dropLast(1)
            folders.indices.forEach { i ->
                val folder = folders.take(i + 1).joinToString("/")
                if (seenFolders.add(folder) && !isSafe(folders[i])) skipped += SkippedRename(folder, "This folder name can't be stored on FAT/exFAT. Folders aren't renamed automatically: rename it yourself, then run the check again.")
            }
            val name = path.substringAfterLast('/')
            val safe = fix(name)
            if (safe == name) { fine++; return@forEach }
            val target = RelativePaths.join(RelativePaths.parentOf(path), safe)
            if (target.lowercase() in taken) skipped += SkippedRename(path, "The safe name \"$safe\" is already taken in this folder.")
            else { taken += target.lowercase(); renames += PlannedRename(path, target) }
        }
        // FAT ignores capitals, so two files that differ only by capitals can't live in one folder.
        paths.groupBy { it.lowercase() }.filterValues { it.size > 1 }.values.forEach { group ->
            group.sorted().drop(1).forEach { skipped += SkippedRename(it, "Differs from \"${group.sorted().first()}\" only by capital letters. An SD card can't hold both.") }
        }
        return RenamePlan(renames, skipped.sortedBy { it.path.lowercase() }, fine)
    }
}
