package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RomScannerTest {
    @Test
    fun detectsCommonDiscPatterns() {
        val entries = listOf(
            RomEntry("psx/Final Fantasy VII (Disc 1).chd", "Final Fantasy VII (Disc 1).chd"),
            RomEntry("psx/Final Fantasy VII (Disc 2).chd", "Final Fantasy VII (Disc 2).chd"),
            RomEntry("psx/Final Fantasy VII (Disc 3).chd", "Final Fantasy VII (Disc 3).chd"),
        )

        val result = RomScanner.scan(entries)

        assertEquals(1, result.discSets.size)
        assertEquals("Final Fantasy VII", result.discSets.first().title)
    }

    @Test
    fun ignoresSingleDiscGames() {
        val entries = listOf(
            RomEntry("psx/Metal Gear Solid (Disc 1).chd", "Metal Gear Solid (Disc 1).chd"),
            RomEntry("psx/Crash Bandicoot.chd", "Crash Bandicoot.chd"),
        )

        val result = RomScanner.scan(entries)

        assertTrue(result.discSets.isEmpty())
    }

    @Test
    fun buildsEsDeFolderAsFilePlan() {
        val entries = listOf(
            RomEntry("psx/Xenogears (Disc 1).chd", "Xenogears (Disc 1).chd"),
            RomEntry("psx/Xenogears (Disc 2).chd", "Xenogears (Disc 2).chd"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.EsDe)

        assertTrue(plan.conflicts.isEmpty())
        assertEquals("psx/Xenogears.m3u/Xenogears.m3u", plan.changes.first().detailPath)
        assertEquals(4, plan.operations.size)
    }

    @Test
    fun buildsOtherFrontendPlaylistPlanWithoutMovingDiscs() {
        val entries = listOf(
            RomEntry("saturn/Panzer Dragoon Saga (Disc 1).cue", "Panzer Dragoon Saga (Disc 1).cue"),
            RomEntry("saturn/Panzer Dragoon Saga (Disc 2).cue", "Panzer Dragoon Saga (Disc 2).cue"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.Other)

        assertTrue(plan.conflicts.isEmpty())
        assertEquals("saturn/Panzer Dragoon Saga.m3u", plan.changes.first().detailPath)
        assertEquals(1, plan.operations.size)
        assertTrue(plan.operations.single() is FileOperation.WriteTextFile)
        assertTrue(
            plan.changes.first().targetFiles == entries.map { it.relativePath }
        )
    }

    @Test
    fun excludesCueCompanionBinsFromPlaylist() {
        val entries = listOf(
            RomEntry("saturn/Panzer Dragoon Saga (Disc 1).bin", "Panzer Dragoon Saga (Disc 1).bin"),
            RomEntry("saturn/Panzer Dragoon Saga (Disc 1).cue", "Panzer Dragoon Saga (Disc 1).cue"),
            RomEntry("saturn/Panzer Dragoon Saga (Disc 2).bin", "Panzer Dragoon Saga (Disc 2).bin"),
            RomEntry("saturn/Panzer Dragoon Saga (Disc 2).cue", "Panzer Dragoon Saga (Disc 2).cue"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.Other)

        val playlist = plan.operations.single() as FileOperation.WriteTextFile
        assertEquals(
            "Panzer Dragoon Saga (Disc 1).cue\nPanzer Dragoon Saga (Disc 2).cue",
            playlist.contents,
        )
    }

    @Test
    fun buildsOtherFrontendPlaylistWithoutMovingDiscs() {
        val entries = listOf(
            RomEntry("dreamcast/Shenmue (Disc 1).chd", "Shenmue (Disc 1).chd"),
            RomEntry("dreamcast/Shenmue (Disc 2).chd", "Shenmue (Disc 2).chd"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.Other)

        assertTrue(plan.conflicts.isEmpty())
        assertEquals("dreamcast/Shenmue.m3u", plan.changes.first().detailPath)
        assertEquals(1, plan.operations.size)
        assertTrue(plan.operations.single() is FileOperation.WriteTextFile)
        assertEquals(
            entries.map { it.relativePath },
            plan.changes.first().targetFiles,
        )
    }

    @Test
    fun movesPs2DiscsWithoutCreatingAPlaylist() {
        val entries = listOf(
            RomEntry("ps2/Xenosaga Disc 1.iso", "Xenosaga Disc 1.iso"),
            RomEntry("ps2/Xenosaga Disc 2.iso", "Xenosaga Disc 2.iso"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.EsDe)

        assertTrue(plan.conflicts.isEmpty())
        assertEquals("ps2/Xenosaga", plan.changes.single().detailPath)
        assertTrue(plan.operations.none { it is FileOperation.WriteTextFile })
        assertEquals(
            listOf("ps2/Xenosaga/Xenosaga Disc 1.iso", "ps2/Xenosaga/Xenosaga Disc 2.iso"),
            plan.changes.single().targetFiles,
        )
    }

    @Test
    fun usesHiddenFolderSourcesWhilePlanningOutputAtTheSystemFolder() {
        val entries = listOf(
            RomEntry(
                relativePath = "psx/Parasite Eve Disc 1.chd",
                fileName = "Parasite Eve Disc 1.chd",
                sourcePath = "psx/.imports/Parasite Eve Disc 1.chd",
            ),
            RomEntry(
                relativePath = "psx/Parasite Eve Disc 2.chd",
                fileName = "Parasite Eve Disc 2.chd",
                sourcePath = "psx/.imports/Parasite Eve Disc 2.chd",
            ),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.EsDe)

        assertEquals("psx/Parasite Eve.m3u/Parasite Eve.m3u", plan.changes.single().detailPath)
        assertEquals(
            "psx/.imports/Parasite Eve Disc 1.chd",
            (plan.operations[1] as FileOperation.MoveFile).sourcePath,
        )
    }

    @Test
    fun skipsOnlyConflictingDiscSets() {
        val entries = listOf(
            RomEntry("psx/Xenogears (Disc 1).chd", "Xenogears (Disc 1).chd"),
            RomEntry("psx/Xenogears (Disc 2).chd", "Xenogears (Disc 2).chd"),
            RomEntry("psx/Xenogears.m3u", "Xenogears.m3u"),
            RomEntry("psx/Grandia (Disc 1).chd", "Grandia (Disc 1).chd"),
            RomEntry("psx/Grandia (Disc 2).chd", "Grandia (Disc 2).chd"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.Other)

        assertEquals(1, plan.conflicts.size)
        assertEquals("Skipped Xenogears: target already exists: psx/Xenogears.m3u", plan.conflicts.single())
        assertEquals(1, plan.changes.size)
        assertEquals("Grandia", plan.changes.single().title)
    }

    @Test
    fun discFolderLayoutMovesDiscsIntoAGameFolderAndWritesPlaylistBesideIt() {
        val entries = listOf(
            RomEntry("psx/Final Fantasy VII (Disc 1).chd", "Final Fantasy VII (Disc 1).chd"),
            RomEntry("psx/Final Fantasy VII (Disc 2).chd", "Final Fantasy VII (Disc 2).chd"),
        )

        val plan = ChangePlanner.buildPlan(RomScanner.scan(entries), FrontendPreset.DiscFolder)

        assertTrue(plan.conflicts.isEmpty())
        assertEquals("psx/Final Fantasy VII.m3u", plan.changes.single().detailPath)
        assertEquals(FileOperation.CreateDirectory("psx/Final Fantasy VII"), plan.operations.first())
        val moves = plan.operations.filterIsInstance<FileOperation.MoveFile>()
        assertEquals(listOf("psx/Final Fantasy VII/Final Fantasy VII (Disc 1).chd", "psx/Final Fantasy VII/Final Fantasy VII (Disc 2).chd"), moves.map { it.targetPath })
        val playlist = plan.operations.filterIsInstance<FileOperation.WriteTextFile>().single()
        assertEquals("Final Fantasy VII/Final Fantasy VII (Disc 1).chd\nFinal Fantasy VII/Final Fantasy VII (Disc 2).chd", playlist.contents)
    }

    private fun ffvii(withPlaylist: String? = null): List<RomEntry> = buildList {
        add(RomEntry("psx/Final Fantasy VII (Disc 1).chd", "Final Fantasy VII (Disc 1).chd"))
        add(RomEntry("psx/Final Fantasy VII (Disc 2).chd", "Final Fantasy VII (Disc 2).chd"))
        if (withPlaylist != null) add(RomEntry("psx/Final Fantasy VII.m3u", "Final Fantasy VII.m3u"))
    }
    private val beside = "Final Fantasy VII (Disc 1).chd\nFinal Fantasy VII (Disc 2).chd\n"

    @Test
    fun existingPlaylistIsLeftAloneUnlessReplacingIsRequested() {
        val plan = ChangePlanner.buildPlan(RomScanner.scan(ffvii(beside)), FrontendPreset.DiscFolder) { beside }

        assertTrue(plan.changes.isEmpty())
        assertTrue(plan.conflicts.single().contains("already exists"))
    }

    @Test
    fun replacingAnExistingPlaylistSetsItAsideFirstAndRemovesItLast() {
        val plan = ChangePlanner.buildPlan(RomScanner.scan(ffvii(beside)), FrontendPreset.DiscFolder, replaceExistingPlaylists = true) { beside }

        assertTrue(plan.conflicts.isEmpty())
        val ops = plan.operations
        assertEquals(FileOperation.RetireFile("psx/Final Fantasy VII.m3u", "psx/Final Fantasy VII.m3u.mimir-old"), ops.first())
        assertEquals(FileOperation.DiscardFile("psx/Final Fantasy VII.m3u.mimir-old"), ops.last())
        assertTrue(ops[ops.size - 2] is FileOperation.WriteTextFile)
        assertTrue(plan.changes.single().sourceFiles.contains("psx/Final Fantasy VII.m3u"))
    }

    @Test
    fun folderAsFileReplacementFreesTheNameBeforeCreatingTheFolder() {
        val plan = ChangePlanner.buildPlan(RomScanner.scan(ffvii(beside)), FrontendPreset.EsDe, replaceExistingPlaylists = true) { beside }

        assertTrue(plan.conflicts.isEmpty())
        assertTrue(plan.operations[0] is FileOperation.RetireFile)
        assertEquals(FileOperation.CreateDirectory("psx/Final Fantasy VII.m3u"), plan.operations[1])
        assertEquals("psx/Final Fantasy VII.m3u/Final Fantasy VII.m3u", plan.operations.filterIsInstance<FileOperation.WriteTextFile>().single().relativePath)
    }

    @Test
    fun aPlaylistThatListsOtherFilesIsNeverReplaced() {
        val custom = beside + "Bonus Disc.chd\n"
        val plan = ChangePlanner.buildPlan(RomScanner.scan(ffvii(custom)), FrontendPreset.DiscFolder, replaceExistingPlaylists = true) { custom }

        assertTrue(plan.changes.isEmpty())
        assertTrue(plan.conflicts.single().contains("left alone"))
    }

    @Test
    fun layoutWithoutMovesHasNothingToReplace() {
        val plan = ChangePlanner.buildPlan(RomScanner.scan(ffvii(beside)), FrontendPreset.Other, replaceExistingPlaylists = true) { beside }

        assertTrue(plan.changes.isEmpty())
        assertTrue(plan.operations.none { it is FileOperation.RetireFile })
    }
}
