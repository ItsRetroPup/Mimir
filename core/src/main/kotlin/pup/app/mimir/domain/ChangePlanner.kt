package pup.app.mimir.domain

object ChangePlanner {
    /** Suffix of the temporary name an old playlist gets while its game is reorganised. */
    const val RETIRED_SUFFIX = ".mimir-old"

    /**
     * @param replaceExistingPlaylists also reorganise games that already have a playlist next to their discs.
     *  Only a playlist that lists exactly that game's discs is replaced; any other is left alone with a notice.
     * @param readPlaylist returns the text of the file at a relative path, or null if it cannot be read.
     */
    fun buildPlan(
        scanResult: ScanResult,
        preset: FrontendPreset,
        replaceExistingPlaylists: Boolean = false,
        readPlaylist: (String) -> String? = { null },
    ): OperationPlan {
        val operations = mutableListOf<FileOperation>()
        val changes = mutableListOf<PlannedChange>()
        val conflicts = mutableListOf<String>()
        val existingPaths = scanResult.allEntries
            .map { it.relativePath }
            .toMutableSet()
        val reservedPaths = mutableSetOf<String>()

        scanResult.discSets.forEach { discSet ->
            val plan = when {
                discSet.parentPath.split('/').any { it.equals("ps2", ignoreCase = true) } ->
                    buildPs2Plan(discSet)
                else -> when (preset.layout) {
                    FrontendLayout.FolderAsFile -> buildFolderAsFilePlan(discSet)
                    FrontendLayout.PlaylistAtRootWithoutMoves -> buildRootPlaylistWithoutMovesPlan(discSet)
                    FrontendLayout.PlaylistAtRootWithDiscFolder -> buildRootPlaylistPlan(discSet)
                }
            }

            // A game that already has its playlist: replace it only when asked, and only when it is one Mimir understands.
            val oldPlaylist = RelativePaths.join(discSet.parentPath, "${discSet.title}.m3u")
            val backup = oldPlaylist + RETIRED_SUFFIX
            var replacing = false
            if (replaceExistingPlaylists && oldPlaylist in existingPaths && plan.playlistPath != null && plan.moves.isNotEmpty()) {
                if (playlistListsExactly(readPlaylist(oldPlaylist), discSet)) {
                    replacing = true
                } else {
                    conflicts += "Skipped ${discSet.title}: its playlist lists other files, so it was left alone."
                    return@forEach
                }
            }

            val discSetConflicts = mutableListOf<String>()
            val allTargets = plan.createdDirectories + plan.createdFiles + listOfNotNull(backup.takeIf { replacing })
            allTargets.forEach { path ->
                val isTheReplacedPlaylist = replacing && path == oldPlaylist
                if ((path in existingPaths && !isTheReplacedPlaylist) || !reservedPaths.add(path)) {
                    discSetConflicts += "Skipped ${discSet.title}: target already exists: $path"
                }
            }

            if (discSetConflicts.isNotEmpty()) {
                conflicts += discSetConflicts
                return@forEach
            }

            val changeOperations = buildList {
                // The old playlist steps aside first, because its name is wanted by the new playlist or the new folder.
                if (replacing) add(FileOperation.RetireFile(oldPlaylist, backup))
                addAll(plan.createdDirectories.map(FileOperation::CreateDirectory))
                addAll(plan.moves.map { FileOperation.MoveFile(it.first, it.second) })
                if (plan.playlistPath != null) {
                    add(FileOperation.WriteTextFile(plan.playlistPath, plan.playlistContents.orEmpty()))
                }
                // Only once everything else worked is the old playlist removed for good.
                if (replacing) add(FileOperation.DiscardFile(backup))
            }
            operations += changeOperations
            changes += PlannedChange(
                title = discSet.title,
                sourceFiles = discSet.entries.map { it.relativePath } + listOfNotNull(oldPlaylist.takeIf { replacing }),
                targetFiles = plan.targetFiles,
                detailLabel = if (plan.playlistPath == null) "Disc folder" else "Playlist",
                detailPath = plan.playlistPath ?: plan.createdDirectories.single(),
                operations = changeOperations,
            )
        }

        return OperationPlan(
            mode = ToolMode.MultiDiscOrganizer,
            preset = preset,
            changes = changes,
            operations = operations,
            conflicts = conflicts.distinct(),
        )
    }

    /** True when the playlist text names exactly the discs of this game (comments and blank lines ignored). */
    private fun playlistListsExactly(contents: String?, discSet: DiscGameSet): Boolean {
        if (contents == null) return false
        val expected = discSet.entries.map { it.fileName }.filterNot(::isTrackFile).toSet()
        val actual = contents.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
        return expected.isNotEmpty() && actual == expected
    }

    private fun buildFolderAsFilePlan(discSet: DiscGameSet): InternalPlan {
        val folderName = "${discSet.title}.m3u"
        val containerPath = RelativePaths.join(discSet.parentPath, folderName)
        val playlistPath = RelativePaths.join(containerPath, "${discSet.title}.m3u")
        val moves = discSet.entries.map { entry ->
            entry.sourcePath to RelativePaths.join(containerPath, entry.fileName)
        }
        val playlistContents = moves
            .filterNot { (_, target) -> isTrackFile(RelativePaths.nameOf(target)) }
            .joinToString("\n") { (_, target) ->
                RelativePaths.nameOf(target)
            }
        return InternalPlan(
            createdDirectories = listOf(containerPath),
            moves = moves,
            targetFiles = moves.map { it.second },
            createdFiles = moves.map { it.second } + playlistPath,
            playlistPath = playlistPath,
            playlistContents = playlistContents,
        )
    }

    private fun buildRootPlaylistPlan(discSet: DiscGameSet): InternalPlan {
        val discFolder = RelativePaths.join(discSet.parentPath, discSet.title)
        val playlistPath = RelativePaths.join(discSet.parentPath, "${discSet.title}.m3u")
        val moves = discSet.entries.map { entry ->
            entry.sourcePath to RelativePaths.join(discFolder, entry.fileName)
        }
        val playlistContents = moves
            .filterNot { (_, target) -> isTrackFile(RelativePaths.nameOf(target)) }
            .joinToString("\n") { (_, target) ->
                val folderName = RelativePaths.nameOf(discFolder)
                "$folderName/${RelativePaths.nameOf(target)}"
            }
        return InternalPlan(
            createdDirectories = listOf(discFolder),
            moves = moves,
            targetFiles = moves.map { it.second },
            createdFiles = moves.map { it.second } + playlistPath,
            playlistPath = playlistPath,
            playlistContents = playlistContents,
        )
    }

    private fun buildRootPlaylistWithoutMovesPlan(discSet: DiscGameSet): InternalPlan {
        val playlistPath = RelativePaths.join(discSet.parentPath, "${discSet.title}.m3u")
        val playlistContents = discSet.entries
            .filterNot { isTrackFile(it.fileName) }
            .joinToString("\n") { entry -> entry.fileName }
        return InternalPlan(
            createdDirectories = emptyList(),
            moves = emptyList(),
            targetFiles = discSet.entries.map { it.relativePath },
            createdFiles = listOf(playlistPath),
            playlistPath = playlistPath,
            playlistContents = playlistContents,
        )
    }

    private fun buildPs2Plan(discSet: DiscGameSet): InternalPlan {
        val discFolder = RelativePaths.join(discSet.parentPath, discSet.title)
        val moves = discSet.entries.map { entry ->
            entry.sourcePath to RelativePaths.join(discFolder, entry.fileName)
        }
        return InternalPlan(
            createdDirectories = listOf(discFolder),
            moves = moves,
            targetFiles = moves.map { it.second },
            createdFiles = moves.map { it.second },
            playlistPath = null,
            playlistContents = null,
        )
    }

    private data class InternalPlan(
        val createdDirectories: List<String>,
        val moves: List<Pair<String, String>>,
        val targetFiles: List<String>,
        val createdFiles: List<String>,
        val playlistPath: String?,
        val playlistContents: String?,
    )

    /** Track data belongs to its CUE or GDI, so it never goes in a playlist. */
    private fun isTrackFile(name: String): Boolean =
        name.hasExtension("bin") || RomScanner.trackSuffix.containsMatchIn(name.substringBeforeLast('.'))

    private fun String.hasExtension(extension: String): Boolean =
        substringAfterLast('.', missingDelimiterValue = "").equals(extension, ignoreCase = true)
}
