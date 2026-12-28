package pup.app.mimir.domain

/**
 * Makes sure a CUE or GDI sheet never moves without its tracks. The planner groups files by name, but a
 * track can be called anything ("track01.bin"), so this reads each sheet that is about to move.
 */
object DiscTrackMoves {
    /**
     * @param entries every scanned file.
     * @param readText returns a sheet's text, given its source path, or null if it can't be read.
     * @return the plan with the missing track moves added. A game whose tracks are missing or can't be worked
     *  out is left out of the plan, with a note saying why.
     */
    fun complete(plan: OperationPlan, entries: List<RomEntry>, readText: (String) -> String?): OperationPlan {
        val folders = plan.operations.filterIsInstance<FileOperation.MoveFile>().map { RelativePaths.parentOf(it.sourcePath) }.toSet()
        if (folders.isEmpty()) return plan
        val bySource = entries.associateBy { it.sourcePath.lowercase() }
        // Which sheets use each track, so a track shared with another game is never taken away from it.
        val sheets = entries.filter { DiscDescriptors.isDescriptor(it.fileName) && RelativePaths.parentOf(it.sourcePath) in folders }.associate { sheet ->
            sheet.sourcePath to runCatching { tracksOf(sheet, bySource, readText) }
        }
        val conflicts = plan.conflicts.toMutableList()
        val changes = plan.changes.mapNotNull { change ->
            runCatching { withTracks(change, sheets, bySource) }
                .getOrElse { conflicts += "Skipped ${change.title}: ${it.message}"; null }
        }
        return plan.copy(changes = changes, operations = changes.flatMap { it.operations }, conflicts = conflicts.distinct())
    }

    private fun tracksOf(sheet: RomEntry, bySource: Map<String, RomEntry>, readText: (String) -> String?): List<RomEntry> {
        val text = requireNotNull(readText(sheet.sourcePath)) { "${sheet.fileName} could not be read." }
        val names = DiscDescriptors.trackNames(sheet.fileName, text)
        require(names.isNotEmpty()) { "${sheet.fileName} doesn't list any track files." }
        return names.distinct().map { name ->
            require('/' !in name && '\\' !in name) { "${sheet.fileName} uses a track in another folder: $name" }
            val path = RelativePaths.join(RelativePaths.parentOf(sheet.sourcePath), name)
            requireNotNull(bySource[path.lowercase()]) { "${sheet.fileName} needs a track that is missing: $name" }
        }.distinctBy { it.sourcePath }
    }

    private fun withTracks(change: PlannedChange, sheets: Map<String, Result<List<RomEntry>>>, bySource: Map<String, RomEntry>): PlannedChange {
        val moves = change.operations.filterIsInstance<FileOperation.MoveFile>()
        val targets = moves.associate { it.sourcePath to it.targetPath }.toMutableMap()
        val extra = mutableListOf<FileOperation.MoveFile>()
        moves.filter { it.sourcePath in sheets }.forEach { move ->
            sheets.getValue(move.sourcePath).getOrThrow().forEach { track ->
                val target = RelativePaths.join(RelativePaths.parentOf(move.targetPath), track.fileName)
                val planned = targets[track.sourcePath]
                require(planned == null || planned == target) { "${track.fileName} would end up in two places." }
                if (planned == null) {
                    targets[track.sourcePath] = target
                    extra += FileOperation.MoveFile(track.sourcePath, target)
                }
            }
        }
        sheets.forEach { (sheet, tracks) ->
            if (sheet !in targets) tracks.getOrNull().orEmpty().forEach { track ->
                require(track.sourcePath !in targets) { "${track.fileName} is also used by ${RelativePaths.nameOf(sheet)}." }
            }
        }
        if (extra.isEmpty()) return change
        val lastMove = change.operations.indexOfLast { it is FileOperation.MoveFile }
        return change.copy(
            sourceFiles = change.sourceFiles + extra.map { bySource.getValue(it.sourcePath.lowercase()).relativePath },
            targetFiles = change.targetFiles + extra.map { it.targetPath },
            operations = change.operations.take(lastMove + 1) + extra + change.operations.drop(lastMove + 1),
        )
    }
}
