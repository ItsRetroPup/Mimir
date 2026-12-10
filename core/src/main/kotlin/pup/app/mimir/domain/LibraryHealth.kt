package pup.app.mimir.domain

enum class HealthSeverity(val label: String) { Problem("Problem"), Warning("Warning") }

data class HealthIssue(val path: String, val severity: HealthSeverity, val message: String)

/**
 * Looks for things in a ROM folder that will break a game or a frontend: playlists and disc descriptors that point at
 * files which aren't there, discs of a set that are missing, empty files, and loose track files nothing refers to.
 * It works on a list of file paths and sizes plus a way to read small text files, so it can be tested without a disk,
 * and it only reports: nothing is changed.
 */
object LibraryHealth {
    private val trackExtensions = setOf("bin", "img", "raw")
    private val discExtensions = setOf("cue", "gdi", "chd", "iso", "rvz", "m3u", "pbp", "cso")

    /** [files] maps each path (relative, with "/") to its size. [readText] returns a small text file's contents, or null if unreadable. */
    fun check(files: Map<String, Long>, readText: (String) -> String?): List<HealthIssue> {
        val issues = mutableListOf<HealthIssue>()
        val byLowercase = files.keys.associateBy { it.lowercase() }
        val referenced = mutableSetOf<String>()

        files.keys.sorted().forEach { path ->
            when (LibraryKinds.extensionOf(path.substringAfterLast('/'))) {
                "cue", "gdi", "m3u" -> {
                    val text = readText(path)
                    if (text == null) { issues += HealthIssue(path, HealthSeverity.Warning, "Could not be read."); return@forEach }
                    val kind = path.substringAfterLast('.').lowercase()
                    val references = references(kind, text)
                    if (references.isEmpty()) issues += HealthIssue(path, HealthSeverity.Problem, "Does not list any files.")
                    references.forEach { reference ->
                        val target = resolve(RelativePaths.parentOf(path), reference)
                        when {
                            target == null -> issues += HealthIssue(path, HealthSeverity.Problem, "\"$reference\" points outside the folder.")
                            target in files -> referenced += target
                            byLowercase[target.lowercase()] != null -> {
                                referenced += byLowercase.getValue(target.lowercase())
                                issues += HealthIssue(path, HealthSeverity.Warning, "\"$reference\" only matches the real file name apart from capitals. It may fail on Linux and Android.")
                            }
                            else -> issues += HealthIssue(path, HealthSeverity.Problem, "Refers to \"$reference\", which is missing.")
                        }
                    }
                }
            }
        }

        files.forEach { (path, size) ->
            val extension = LibraryKinds.extensionOf(path.substringAfterLast('/'))
            if (size == 0L && extension in LibraryKinds.gameExtensions) issues += HealthIssue(path, HealthSeverity.Problem, "The file is empty.")
        }

        // Loose track files: only worth mentioning in a folder that has disc descriptors, where they clearly belong to something.
        val foldersWithDescriptors = files.keys.filter { LibraryKinds.extensionOf(it.substringAfterLast('/')) in setOf("cue", "gdi") }.map { RelativePaths.parentOf(it) }.toSet()
        files.keys.filter { LibraryKinds.extensionOf(it.substringAfterLast('/')) in trackExtensions && it !in referenced && RelativePaths.parentOf(it) in foldersWithDescriptors }
            .forEach { issues += HealthIssue(it, HealthSeverity.Warning, "No CUE or GDI in this folder uses this file.") }

        issues += missingDiscs(files.keys)
        return issues.sortedWith(compareBy<HealthIssue> { it.severity.ordinal }.thenBy { it.path.lowercase() })
    }

    /** Sets such as "Game (Disc 1)" and "Game (Disc 3)" with no disc 2. Only counts one file per disc, whatever its format. */
    private fun missingDiscs(paths: Collection<String>): List<HealthIssue> {
        val discs = paths.filter { LibraryKinds.extensionOf(it.substringAfterLast('/')) in discExtensions }
            .mapNotNull { path -> RomScanner.parseDisc(path.substringAfterLast('/'))?.let { Triple(RelativePaths.parentOf(path), it.title.lowercase(), it) to path } }
        return discs.groupBy { it.first.first to it.first.second }.mapNotNull { (_, group) ->
            val numbers = group.map { it.first.third.discNumber }.toSet()
            val missing = (1..numbers.max()).filter { it !in numbers }
            if (missing.isEmpty()) null
            else HealthIssue(group.minOf { it.second }, HealthSeverity.Warning, "\"${group.first().first.third.title}\" has discs ${numbers.sorted().joinToString(", ")} but disc ${missing.joinToString(", ")} is missing.")
        }
    }

    private fun references(kind: String, text: String): List<String> = when (kind) {
        "cue" -> Regex("(?im)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))").findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
        "gdi" -> text.lineSequence().drop(1).mapNotNull { Regex("^\\s*\\d+\\s+\\d+\\s+\\d+\\s+\\d+\\s+(?:\"([^\"]+)\"|(\\S+))").find(it)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } } }.toList()
        else -> text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
    }

    /** Joins a reference onto the descriptor's folder, following "..". Returns null if it would leave the scanned folder. */
    private fun resolve(parent: String, reference: String): String? {
        if (reference.startsWith('/') || Regex("^[A-Za-z]:").containsMatchIn(reference)) return null
        val stack = parent.split('/').filter { it.isNotBlank() }.toMutableList()
        reference.replace('\\', '/').split('/').forEach { part ->
            when (part) { ".." -> if (stack.isEmpty()) return null else stack.removeAt(stack.lastIndex); "", "." -> Unit; else -> stack += part }
        }
        return stack.joinToString("/")
    }
}
