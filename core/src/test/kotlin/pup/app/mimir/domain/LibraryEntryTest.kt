package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryEntryTest {
    private fun d(path: String, size: Long = 100) = LibraryKinds.describe(path, size)

    @Test fun nonGamesAreLeftOut() {
        assertNull(d("PS1/cover.jpg")); assertNull(d("PS1/readme.txt")); assertNull(d("gba/.hidden.gba")); assertNull(d("Game.sav"))
    }

    @Test fun compressedFormatsAreMarkedAndNeedNoTool() {
        listOf("PS1/Game.chd", "GC/Game.rvz", "3ds/Game.zcci", "switch/Game.nsz", "gba/Game.zip").forEach {
            val e = d(it)!!; assertEquals(it, LibraryState.Compressed, e.state); assertNull(it, e.suggestedTool)
        }
    }

    @Test fun suggestedToolsFollowFormatAndSystemFolder() {
        assertEquals(DesktopTool.Chd, d("PS1/Game.cue")!!.suggestedTool)
        assertEquals(DesktopTool.Chd, d("Sony - PlayStation 2/Game.iso")!!.suggestedTool)
        assertEquals(DesktopTool.Rvz, d("gamecube/Game.iso")!!.suggestedTool)
        assertEquals(DesktopTool.Xiso, d("xbox/Game.iso")!!.suggestedTool)
        assertEquals(DesktopTool.Zcci, d("3ds/Game.3ds")!!.suggestedTool)
        assertEquals(DesktopTool.Nsz, d("switch/Game.nsp")!!.suggestedTool)
        assertEquals(DesktopTool.Archive, d("snes/Game.sfc")!!.suggestedTool)
        assertNull(d("ps1/track01.bin")!!.suggestedTool)
    }

    @Test fun systemComesFromTheFirstFolder() {
        assertEquals("PS1", d("Sony - PlayStation/Sub/Game.cue")!!.system)    // known folder names get a tidy label
        assertEquals("My Collection", d("My Collection/a/b/Game.gba")!!.system)
        assertEquals("Top level", d("Game.gba")!!.system)
        assertEquals("ISO", d("x/Game.ISO")!!.format)
    }

    private val games = listOf(
        d("PS1/B Game.chd", 10)!!, d("PS1/A Game.cue", 700)!!, d("GBA/C Game.gba", 5)!!, d("GBA/D Game.zip", 3)!!,
    )

    @Test fun filtersSearchBySystemAndState() {
        assertEquals(listOf("A Game.cue", "B Game.chd"), LibraryFilter(system = "PS1").apply(games).map { it.name })
        assertEquals(listOf("A Game.cue", "C Game.gba"), LibraryFilter(state = LibraryState.NotCompressed).apply(games).map { it.name })
        assertEquals(listOf("B Game.chd"), LibraryFilter(query = "game.chd").apply(games).map { it.name })
        assertEquals(listOf("D Game.zip"), LibraryFilter(query = "gba zip").apply(games).map { it.name })   // words can be a folder and a format
        assertEquals(listOf("A Game.cue"), LibraryFilter(query = "ps1 cue").apply(games).map { it.name })
    }

    @Test fun sortsBySizeAndReverses() {
        assertEquals(listOf("D Game.zip", "C Game.gba", "B Game.chd", "A Game.cue"), LibraryFilter(sort = LibrarySort.Size).apply(games).map { it.name })
        assertEquals(listOf("A Game.cue", "B Game.chd", "C Game.gba", "D Game.zip"), LibraryFilter(sort = LibrarySort.Size, descending = true).apply(games).map { it.name })
    }
}

class LibrarySelectionTest {
    @Test fun groupsTickedGamesByToolAndSkipsCompressedOnes() {
        val picked = listOf("PS1/A.cue", "PS1/B.iso", "gba/C.gba", "PS1/Done.chd").map { LibraryKinds.describe(it, 10)!! }
        val groups = LibrarySelection.byTool(picked)
        assertEquals(listOf(DesktopTool.Archive, DesktopTool.Chd).toSet(), groups.keys.toSet())
        assertEquals(listOf("A.cue", "B.iso"), groups.getValue(DesktopTool.Chd).map { it.name })
        assertEquals(emptyMap<DesktopTool, List<LibraryEntry>>(), LibrarySelection.byTool(listOf(LibraryKinds.describe("PS1/Done.chd", 1)!!)))
    }
}
