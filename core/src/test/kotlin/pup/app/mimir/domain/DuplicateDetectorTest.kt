package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class DuplicateDetectorTest {
    private fun game(path: String, content: String = "game") = LibraryGame(path, listOf(path), listOf(LibraryContent(path, content.byteInputStream().use { RomFingerprint.read(it) })))
    @Test fun findsCrossFormatContentDuplicatesWithoutGroupingDifferentRegions() {
        val groups = DuplicateDetector.groups(listOf(game("a.zip"), game("b.gb"), game("c (Japan).gb", "different")))
        assertEquals(listOf("a.zip", "b.gb"), groups.single().games.map { it.path })
    }
    @Test fun distinctDiscsAreNeverGroupedEvenWithIdenticalBytes() {
        assertTrue(DuplicateDetector.groups(listOf(game("Game (Disc 1).chd"), game("Game (Disc 2).chd"))).isEmpty())
    }
    @Test fun singleSharedTrackDoesNotMakeWholeDiscDuplicate() {
        val a = game("a.cue").copy(contents = listOf(game("track").contents.single(), game("second", "a").contents.single()))
        val b = game("b.cue").copy(contents = listOf(game("track").contents.single(), game("second", "b").contents.single()))
        assertTrue(DuplicateDetector.groups(listOf(a, b)).isEmpty())
    }
    @Test(expected = IllegalArgumentException::class) fun refusesToDeleteKeeper() {
        val group = DuplicateDetector.groups(listOf(game("a.gb"), game("b.gb"))).single()
        DuplicateDetector.replacements(listOf(group), mapOf(group.key to "a.gb"), setOf("a.gb"))
    }
    @Test fun mapsOnlyExplicitlySelectedExtrasToChosenKeeper() {
        val group = DuplicateDetector.groups(listOf(game("a.gb"), game("b.gb"), game("c.gb"))).single()
        assertEquals(mapOf("b.gb" to "a.gb"), DuplicateDetector.replacements(listOf(group), mapOf(group.key to "a.gb"), setOf("b.gb")))
    }
}
