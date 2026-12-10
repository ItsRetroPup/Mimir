package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class LibraryHealthTest {
    private fun check(files: Map<String, String>, sizes: Map<String, Long> = emptyMap()) =
        LibraryHealth.check(files.mapValues { sizes[it.key] ?: it.value.length.toLong().coerceAtLeast(1) }) { files[it] }

    @Test fun cueWithMissingTrackIsAProblem() {
        val issues = check(mapOf("psx/Game.cue" to "FILE \"Game (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352"))
        assertEquals(1, issues.size)
        assertEquals(HealthSeverity.Problem, issues.single().severity)
        assertTrue("Game (Track 1).bin" in issues.single().message)
    }

    @Test fun cueWithItsTrackIsFine() {
        assertTrue(check(mapOf("Game.cue" to "FILE \"Game.bin\" BINARY", "Game.bin" to "x")).isEmpty())
    }

    @Test fun capitalMismatchIsOnlyAWarning() {
        val issues = check(mapOf("Game.cue" to "FILE \"game.bin\" BINARY", "Game.bin" to "x"))
        assertEquals(HealthSeverity.Warning, issues.single().severity)
    }

    @Test fun m3uEntriesAreChecked() {
        val issues = check(mapOf("Game.m3u" to "# comment\nGame (Disc 1).chd\nGame (Disc 2).chd\n", "Game (Disc 1).chd" to "x"))
        assertEquals(1, issues.count { it.severity == HealthSeverity.Problem && "Disc 2" in it.message })
    }

    @Test fun gdiTracksAreChecked() {
        val gdi = "2\n1 0 4 2352 track01.bin 0\n2 600 0 2352 \"track 02.raw\" 0\n"
        val issues = check(mapOf("dc/disc.gdi" to gdi, "dc/track01.bin" to "x"))
        assertEquals(1, issues.size); assertTrue("track 02.raw" in issues.single().message)
    }

    @Test fun referencesOutsideTheFolderAreProblems() {
        assertEquals(HealthSeverity.Problem, check(mapOf("a.m3u" to "../../etc/x.chd")).single().severity)
    }

    @Test fun referencesWithDotDotInsideTheFolderResolve() {
        assertTrue(check(mapOf("lists/a.m3u" to "../psx/Game.chd", "psx/Game.chd" to "x")).isEmpty())
    }

    @Test fun missingDiscInASetIsReported() {
        val issues = check(mapOf("Game (Disc 1).chd" to "x", "Game (Disc 3).chd" to "x"))
        assertTrue(issues.single().message.contains("disc 2 is missing"))
    }

    @Test fun completeSetAndSingleDiscAreFine() {
        assertTrue(check(mapOf("G (Disc 1).chd" to "x", "G (Disc 2).chd" to "x", "H (Disc 1).chd" to "x")).none { "G" in it.message && "missing" in it.message })
    }

    @Test fun emptyGameFilesAreProblems() {
        val issues = check(mapOf("a.gba" to "x"), mapOf("a.gba" to 0L))
        assertEquals("The file is empty.", issues.single().message)
    }

    @Test fun orphanTrackNextToDescriptorsIsAWarning() {
        val issues = check(mapOf("Game.cue" to "FILE \"Game.bin\" BINARY", "Game.bin" to "x", "stray.bin" to "x"))
        assertEquals("stray.bin", issues.single().path)
    }

    @Test fun binInAFolderWithoutDescriptorsIsIgnored() {
        assertTrue(check(mapOf("md/Sonic.bin" to "x")).isEmpty())
    }
}
