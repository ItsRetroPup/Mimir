package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import java.nio.file.*

/** The built-in title lists, bundled into the app (the same files the Android app uses). */
object ShortcutData {
    private fun text(name: String): String =
        requireNotNull(ShortcutData::class.java.getResourceAsStream("/shortcuts/$name")) { "Missing built-in list: $name" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
    fun vita(): List<VitaApp> = VitaCatalog.parse(text("vita_shortcuts.tsv"))
    fun ps4(): List<Ps4Title> = Ps4Catalog.read(text("ps4_titles.csv"))
}

/**
 * Reads and writes the small shortcut files (`.psvita`, `.dpt`) a frontend uses to launch Vita3K and
 * shadPS4 games. Only the chosen folder itself is touched, never its subfolders, and a shortcut is
 * only ever created if nothing is in its way.
 */
object ShortcutFiles {
    /** Shortcut files are a few bytes long; anything bigger is some other file that happens to share the extension. */
    private const val MAX_SHORTCUT_BYTES = 1024L

    private fun shortcutFiles(folder: Path, extension: String): List<Path> {
        val root = SafeFiles.checked(folder)
        require(Files.isDirectory(root)) { "Choose an existing folder." }
        return Files.list(root).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".$extension", ignoreCase = true) && Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.toList()
        }
    }

    private fun readSmall(file: Path): String? = runCatching {
        if (Files.size(file) > MAX_SHORTCUT_BYTES) null else Files.readString(file)
    }.getOrNull()

    /** App ID -> shortcut file, for the Vita shortcuts of [format] already in [folder]. */
    fun existingVita(folder: Path, format: VitaShortcutFormat): Map<String, Path> =
        shortcutFiles(folder, format.extension).mapNotNull { file ->
            readSmall(file)?.let { VitaCatalog.idFromShortcut(format, it) }?.let { it to file }
        }.toMap()

    /** CUSA ID -> shortcut file, for the PS4 shortcuts already in [folder]. */
    fun existingPs4(folder: Path): Map<String, Path> =
        shortcutFiles(folder, "dpt").mapNotNull { file ->
            readSmall(file)?.let(Ps4Shortcuts::idFromShortcut)?.let { it to file }
        }.toMap()

    /** Creates the Vita shortcut and returns its path. Refuses if this game already has one in this format. */
    fun addVita(folder: Path, app: VitaApp, format: VitaShortcutFormat): Path {
        require(app.titleId !in existingVita(folder, format)) { "A shortcut for ${app.titleId} already exists." }
        val root = SafeFiles.checked(folder)
        // The planner picks the file name (falling back to "Title [ID]" if the plain name is taken).
        val taken = Files.list(root).use { s -> s.map { RomEntry(it.fileName.toString(), it.fileName.toString()) }.toList() }
        val plan = VitaAppIdPlanner.buildPlan(listOf(app), taken, format)
        val write = plan.operations.singleOrNull() as? FileOperation.WriteTextFile
            ?: error(plan.conflicts.firstOrNull() ?: "Could not name the shortcut.")
        return create(root, write.relativePath, write.contents)
    }

    /** Creates the PS4 shortcut and returns its path. Refuses if this game already has one. */
    fun addPs4(folder: Path, title: Ps4Title): Path {
        require(title.id !in existingPs4(folder)) { "A shortcut for ${title.id} already exists." }
        return create(SafeFiles.checked(folder), title.fileName, title.contents)
    }

    /** Deletes one shortcut, after checking it is still a small file directly inside [folder]. */
    fun remove(folder: Path, file: Path) {
        val root = SafeFiles.checked(folder)
        val target = SafeFiles.checked(file)
        require(target.parent == root && Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) { "That shortcut is no longer in the folder." }
        Files.delete(target)
    }

    /** CREATE_NEW means an existing file is never overwritten, even if one appears after we looked. */
    private fun create(root: Path, name: String, contents: String): Path {
        val target = SafeFiles.inside(root, name)
        require(target.parent == root) { "Unsafe shortcut name: $name" }
        try {
            Files.writeString(target, contents, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        } catch (error: FileAlreadyExistsException) {
            throw IllegalArgumentException("A file named ${target.fileName} already exists.")
        } catch (error: Exception) {
            runCatching { Files.deleteIfExists(target) }
            throw error
        }
        return target
    }
}
