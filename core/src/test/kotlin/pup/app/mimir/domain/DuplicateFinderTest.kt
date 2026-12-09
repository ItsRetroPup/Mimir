package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class DuplicateFinderTest {
    private fun row(path: String, size: Long, sha256: String) = HashRow(path, size, "0", "0", "0", sha256)

    @Test fun groupsFilesWithTheSameSizeAndHash() {
        val groups = DuplicateFinder.find(listOf(row("a/Game.gba", 100, "AA"), row("Game copy.gba", 100, "aa"), row("other.gba", 100, "bb")))
        val group = groups.single()
        assertEquals(listOf("a/Game.gba", "Game copy.gba").sortedBy { it.length }, group.paths)
        assertEquals(100L, group.wastedBytes)
    }

    @Test fun sameHashButDifferentSizeIsNotADuplicate() {
        assertTrue(DuplicateFinder.find(listOf(row("a", 1, "aa"), row("b", 2, "aa"))).isEmpty())
    }

    @Test fun emptyFilesAreIgnored() {
        assertTrue(DuplicateFinder.find(listOf(row("a", 0, "e3b0"), row("b", 0, "e3b0"))).isEmpty())
    }

    @Test fun biggestWasteComesFirst() {
        val groups = DuplicateFinder.find(listOf(row("s1", 10, "a"), row("s2", 10, "a"), row("b1", 500, "b"), row("b2", 500, "b"), row("b3", 500, "b")))
        assertEquals(listOf(1000L, 10L), groups.map { it.wastedBytes })
    }
}
