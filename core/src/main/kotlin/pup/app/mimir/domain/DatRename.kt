package pup.app.mimir.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** One file that would be given its official name. Both paths are relative to the scanned folder and stay in the same folder. */
@Serializable
data class PlannedRename(val from: String, val to: String)

data class SkippedRename(val path: String, val reason: String)

data class RenamePlan(val renames: List<PlannedRename>, val skipped: List<SkippedRename>, val alreadyCorrect: Int)

/**
 * Works out which verified files should be renamed to the official name from your DAT. Only the file name changes:
 * a file never moves to another folder, and the original extension is kept. A rename that would land on a name
 * that is already taken (by another file, or by another rename) is skipped, never forced.
 */
object RenamePlanner {
    fun plan(results: List<DatCheckRow>, existingPaths: Set<String> = results.map { it.path }.toSet()): RenamePlan {
        val taken = existingPaths.map { it.lowercase() }.toMutableSet()
        val renames = mutableListOf<PlannedRename>()
        val skipped = mutableListOf<SkippedRename>()
        var correct = 0
        results.filter { it.status == DatStatus.Verified && it.gameName != null }.sortedBy { it.path.lowercase() }.forEach { row ->
            val extension = row.path.substringAfterLast('/').substringAfterLast('.', "")
            val official = runCatching { LibraryNaming.safeName(row.gameName!!) }.getOrNull()
            if (official == null) { skipped += SkippedRename(row.path, "The official name can't be used as a file name."); return@forEach }
            val newName = if (extension.isEmpty()) official else "$official.$extension"
            val target = RelativePaths.join(RelativePaths.parentOf(row.path), newName)
            when {
                target == row.path -> correct++
                target.lowercase() == row.path.lowercase() -> { renames += PlannedRename(row.path, target) }   // only capitals differ
                target.lowercase() in taken -> skipped += SkippedRename(row.path, "A file named \"$newName\" already exists here (it may be an identical copy).")
                else -> { taken += target.lowercase(); renames += PlannedRename(row.path, target) }
            }
        }
        return RenamePlan(renames, skipped, correct)
    }
}

@Serializable
private class JournalHeader(val root: String, val createdAt: String)

data class RenameOutcome(val renamed: Int, val failed: List<String>)
data class UndoOutcome(val restored: Int, val failed: List<String>)

/**
 * Does the renames, and remembers each one in a journal file (one line per finished rename) so it can be undone.
 * A rename never overwrites: if the new name is somehow taken by the time we get to it, that file is left alone.
 */
object FileRenamer {
    private val json = Json

    fun apply(root: Path, plan: RenamePlan, journal: Path, createdAt: String, token: StopToken): RenameOutcome {
        Files.createDirectories(journal.parent)
        Files.writeString(journal, json.encodeToString(JournalHeader(root.toString(), createdAt)) + "\n")
        var done = 0
        val failed = mutableListOf<String>()
        for (step in plan.renames) {
            token.check()
            val result = runCatching { move(root, step.from, step.to) }
            if (result.isSuccess) {
                // Written straight away, so even a crash half-way leaves a journal of everything already renamed.
                Files.writeString(journal, json.encodeToString(step) + "\n", StandardOpenOption.APPEND)
                done++
            } else failed += "${step.from}: ${result.exceptionOrNull()?.message}"
        }
        return RenameOutcome(done, failed)
    }

    fun undo(journal: Path): UndoOutcome {
        val lines = Files.readAllLines(journal).filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "The undo record is empty." }
        val root = Path.of(json.decodeFromString<JournalHeader>(lines.first()).root)
        var restored = 0
        val failed = mutableListOf<String>()
        lines.drop(1).map { json.decodeFromString<PlannedRename>(it) }.asReversed().forEach { step ->
            runCatching { move(root, step.to, step.from) }
                .onSuccess { restored++ }
                .onFailure { failed += "${step.to}: ${it.message}" }
        }
        if (failed.isEmpty()) Files.deleteIfExists(journal)
        return UndoOutcome(restored, failed)
    }

    /** The number of renames recorded in a journal, or 0 if there is none. */
    fun journalSize(journal: Path): Int = runCatching { Files.readAllLines(journal).count { it.isNotBlank() } - 1 }.getOrDefault(0).coerceAtLeast(0)

    private fun move(root: Path, from: String, to: String) {
        val source = root.resolve(from).normalize()
        val target = root.resolve(to).normalize()
        require(source.startsWith(root) && target.startsWith(root)) { "Path is outside the folder." }
        require(source.parent == target.parent) { "A rename must stay in its folder." }
        require(Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) { "The file is no longer there." }
        if (from.equals(to, ignoreCase = true)) {
            // Only capitals differ: on a case-insensitive disk the new name "exists" already, so go through a temporary name.
            val temp = source.resolveSibling(".mimir-rename-${System.nanoTime()}")
            Files.move(source, temp)
            try { Files.move(temp, target) }
            catch (e: Exception) {
                // Put the file back under its old name rather than leave it hidden under the temporary one.
                runCatching { Files.move(temp, source) }.onFailure { e.addSuppressed(java.io.IOException("The file is at $temp", it)) }
                throw e
            }
        } else {
            require(!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) { "A file with the new name already exists." }
            Files.move(source, target)   // no REPLACE_EXISTING: never overwrites
        }
    }
}
