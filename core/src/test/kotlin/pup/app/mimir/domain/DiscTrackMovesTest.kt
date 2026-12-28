package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscTrackMovesTest {
    private fun entries(vararg names: String) = names.map { RomEntry("saturn/$it", it) }
    private fun cue(vararg tracks: String) = tracks.joinToString("\n") { "FILE \"$it\" BINARY\n  TRACK 01 MODE1/2352" }
    private fun plan(files: List<RomEntry>, preset: FrontendPreset, sheets: Map<String, String>) =
        DiscTrackMoves.complete(ChangePlanner.buildPlan(RomScanner.scan(files), preset), files) { sheets[it] }
    private fun moves(plan: OperationPlan) = plan.operations.filterIsInstance<FileOperation.MoveFile>()

    private val riven = entries(
        "Riven (Disc 1).cue", "Riven (Disc 1) (Track 1).bin", "Riven (Disc 1) (Track 2).bin",
        "Riven (Disc 2).cue", "Riven (Disc 2) (Track 1).bin", "Riven (Disc 2) (Track 2).bin",
    )
    private val rivenSheets = mapOf(
        "saturn/Riven (Disc 1).cue" to cue("Riven (Disc 1) (Track 1).bin", "Riven (Disc 1) (Track 2).bin"),
        "saturn/Riven (Disc 2).cue" to cue("Riven (Disc 2) (Track 1).bin", "Riven (Disc 2) (Track 2).bin"),
    )

    @Test fun trackFilesStayWithTheirGameInEveryLayout() {
        FrontendPreset.entries.forEach { preset ->
            val plan = plan(riven, preset, rivenSheets)
            assertEquals(preset.name, listOf("Riven"), plan.changes.map { it.title })
            assertTrue(plan.conflicts.isEmpty())
            val playlist = plan.operations.filterIsInstance<FileOperation.WriteTextFile>().single().contents
            assertEquals(2, playlist.lines().size)
            assertTrue(playlist.lines().all { it.endsWith(".cue") })
            if (preset != FrontendPreset.Other) {
                assertEquals(6, moves(plan).size)
                assertEquals(1, moves(plan).map { RelativePaths.parentOf(it.targetPath) }.distinct().size)
            }
        }
    }

    @Test fun tracksWithUnrelatedNamesFollowTheirSheet() {
        val files = entries("Game (Disc 1).cue", "a.bin", "Game (Disc 2).cue", "b.bin")
        val plan = plan(files, FrontendPreset.EsDe, mapOf("saturn/Game (Disc 1).cue" to cue("a.bin"), "saturn/Game (Disc 2).cue" to cue("B.BIN")))
        assertEquals(setOf("saturn/a.bin", "saturn/b.bin"), moves(plan).map { it.sourcePath }.filter { it.endsWith("bin") }.toSet())
        assertTrue(moves(plan).all { it.targetPath.startsWith("saturn/Game.m3u/") })
        assertTrue(plan.operations.last() is FileOperation.WriteTextFile)
    }

    @Test fun gamesWithMissingUnreadableOrSharedTracksAreLeftAlone() {
        val files = entries("Game (Disc 1).cue", "a.bin", "Game (Disc 2).cue", "Other.cue")
        val good = mapOf("saturn/Game (Disc 1).cue" to cue("a.bin"), "saturn/Other.cue" to cue("a.bin"))
        assertTrue(plan(files, FrontendPreset.EsDe, good + ("saturn/Game (Disc 2).cue" to cue("gone.bin"))).changes.isEmpty())
        assertTrue(plan(files, FrontendPreset.EsDe, good).changes.isEmpty())
        val shared = plan(files, FrontendPreset.EsDe, good + ("saturn/Game (Disc 2).cue" to cue("a.bin")))
        assertTrue(shared.changes.isEmpty())
        assertTrue(shared.conflicts.single().contains("Other.cue"))
    }

    @Test fun oneDiscIsNotAMultiDiscGame() {
        val files = entries("Solo (Disc 1).cue", "Solo (Disc 1) (Track 1).bin", "Solo (Disc 1) (Track 2).bin")
        assertTrue(RomScanner.scan(files).discSets.isEmpty())
    }
}
