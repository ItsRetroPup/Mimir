package pup.app.mimir.domain

/**
 * A small pattern that says where each converted file goes, such as `{relative}/{name}.{ext}`.
 * Tokens:
 *  - `{name}`     the game's file name without its extension
 *  - `{ext}`      the new file's extension (chd, rvz, zip …)
 *  - `{folder}`   the name of the folder the original sits in
 *  - `{relative}` the original's folders below the folder you scanned, so subfolders are kept
 *
 * The pattern is relative to the output folder (or to the scanned folder when no output folder is set).
 * Rendering is deliberately strict: a pattern can never point outside that folder, and odd characters
 * in game names are replaced so the result is a valid file name on every system.
 */
object OutputTemplate {
    /** Ready-made patterns for the picker: label, pattern. The first one is what Mimir does without a template. */
    val examples: List<Pair<String, String>> = listOf(
        "Same folders as the originals (default)" to "{relative}/{name}.{ext}",
        "One flat folder" to "{name}.{ext}",
        "A folder for each game" to "{name}/{name}.{ext}",
        "Sorted by file type" to "{ext}/{name}.{ext}",
        "Keep only the game's own folder" to "{folder}/{name}.{ext}",
    )
    const val DEFAULT = "{relative}/{name}.{ext}"

    private val tokens = setOf("name", "ext", "folder", "relative")
    private val tokenPattern = Regex("""\{([^{}]*)}""")
    private val badChars = Regex("""[\u0000-\u001f<>:"|?*\\]""")

    /** Returns a plain-language problem with [template], or null if it is fine. */
    fun problem(template: String): String? {
        if (template.isBlank()) return null
        if (template.startsWith("/") || template.startsWith("\\") || Regex("""^[A-Za-z]:""").containsMatchIn(template)) return "Use a path inside the output folder, not a full path such as /Users/… or C:\\…"
        val unknown = tokenPattern.findAll(template).map { it.groupValues[1] }.firstOrNull { it !in tokens }
        if (unknown != null) return "Unknown piece {$unknown}. Use {name}, {ext}, {folder} or {relative}."
        if (template.replace(tokenPattern, "").let { '{' in it || '}' in it }) return "Curly brackets must hold a piece name, such as {name}."
        val segments = template.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        if (segments.any { it == "." || it == ".." }) return "\"..\" is not allowed, because it would leave the output folder."
        if (segments.isEmpty() || "{name}" !in segments.last()) return "The last part must include {name}, for example {name}.{ext}"
        return null
    }

    /**
     * Fills in the pattern for one file and returns the relative path, using "/" between folders.
     * [relativeFolders] are the original's folders below the scanned folder (empty if it sits directly in it).
     * Throws IllegalArgumentException if the pattern is invalid.
     */
    fun render(template: String, name: String, ext: String, folder: String, relativeFolders: List<String>): String {
        problem(template)?.let { throw IllegalArgumentException(it) }
        val segments = template.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        for (segment in segments) {
            if (segment == "{relative}") { relativeFolders.forEach { clean(it)?.let(out::add) }; continue }
            val filled = tokenPattern.replace(segment) { m ->
                when (m.groupValues[1]) {
                    "name" -> name; "ext" -> ext; "folder" -> folder
                    else -> relativeFolders.joinToString("_")   // {relative} inside a longer segment is flattened
                }
            }
            clean(filled)?.let(out::add)
        }
        require(out.isNotEmpty()) { "The pattern produced an empty file name." }
        return out.joinToString("/")
    }

    /** Makes one path segment safe: bad characters become "_", and names that are only dots or spaces disappear. */
    private fun clean(segment: String): String? {
        val cleaned = segment.replace(badChars, "_").trim().trimEnd('.', ' ')
        return cleaned.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }
}
