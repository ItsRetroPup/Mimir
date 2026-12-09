package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CueMergerTest {
    private val sector = 2352L
    private val threeTracks = """
        FILE "Game (Track 1).bin" BINARY
          TRACK 01 MODE2/2352
            INDEX 01 00:00:00
        FILE "Game (Track 2).bin" BINARY
          TRACK 02 AUDIO
            INDEX 00 00:00:00
            INDEX 01 00:02:00
        FILE "Game (Track 3).bin" BINARY
          TRACK 03 AUDIO
            INDEX 01 00:00:00
    """.trimIndent().lines()

    // Track 1 is 100 sectors; track 2 is 75 * 60 sectors (exactly one minute).
    private fun size(name: String) = when {
        name.contains("Track 1") -> 100 * sector
        name.contains("Track 2") -> 75 * 60 * sector
        else -> 10 * sector
    }

    @Test fun laterTracksMoveForwardByTheSizeOfEarlierFiles() {
        val result = CueMerger.merge(threeTracks, "Game.bin", ::size)
        val text = result.text.lines().map { it.trim() }
        assertEquals(listOf("Game (Track 1).bin", "Game (Track 2).bin", "Game (Track 3).bin"), result.files)
        assertEquals(1, text.count { it.startsWith("FILE") })
        assertEquals("FILE \"Game.bin\" BINARY", text.first())
        // Track 2 starts after 100 sectors = 1 second + 25 frames.
        assertTrue(text.contains("INDEX 00 00:01:25"))
        assertTrue(text.contains("INDEX 01 00:03:25"))
        // Track 3 starts after 100 + 4500 sectors = 4600 sectors = 61 seconds + 25 frames.
        assertTrue(text.contains("INDEX 01 01:01:25"))
        // The first track did not move.
        assertTrue(text.contains("INDEX 01 00:00:00"))
    }

    @Test fun aSingleFileSheetNeedsNoMerge() {
        val single = listOf("FILE \"a.bin\" BINARY", "  TRACK 01 MODE1/2352", "    INDEX 01 00:00:00")
        assertFalse(CueMerger.needsMerge(single)); assertTrue(CueMerger.needsMerge(threeTracks))
        assertThrows(IllegalArgumentException::class.java) { CueMerger.merge(single, "a.bin") { 100 * sector } }
    }

    @Test fun otherLinesSurvive() {
        val cue = listOf("REM GENRE Test", "CATALOG 1234567890123", "FILE \"a.bin\" BINARY", "  TRACK 01 MODE1/2352", "    INDEX 01 00:00:00",
            "FILE \"b.bin\" BINARY", "  TRACK 02 AUDIO", "    PREGAP 00:02:00", "    INDEX 01 00:00:00")
        val text = CueMerger.merge(cue, "x.bin") { 75 * sector }.text
        assertTrue(text.contains("REM GENRE Test")); assertTrue(text.contains("CATALOG 1234567890123")); assertTrue(text.contains("PREGAP 00:02:00"))
        assertTrue(text.contains("INDEX 01 00:01:00"))
    }

    @Test fun refusesWhatItCannotJoinSafely() {
        val wave = listOf("FILE \"a.bin\" BINARY", "  TRACK 01 MODE1/2352", "    INDEX 01 00:00:00", "FILE \"b.wav\" WAVE", "  TRACK 02 AUDIO", "    INDEX 01 00:00:00")
        assertThrows(IllegalArgumentException::class.java) { CueMerger.merge(wave, "x.bin") { sector } }
        // A file that stops part-way through a sector would shift everything after it.
        assertThrows(IllegalArgumentException::class.java) { CueMerger.merge(threeTracks, "x.bin") { sector * 10 + 5 } }
        val mixed = listOf("FILE \"a.bin\" BINARY", "  TRACK 01 MODE1/2048", "    INDEX 01 00:00:00", "FILE \"b.bin\" BINARY", "  TRACK 02 AUDIO", "    INDEX 01 00:00:00")
        assertThrows(IllegalArgumentException::class.java) { CueMerger.merge(mixed, "x.bin") { sector * 100 } }
    }
}
