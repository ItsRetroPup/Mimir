package pup.app.mimir.desktop

import org.junit.Assert.*
import org.junit.Test
import pup.app.mimir.domain.*
import java.nio.file.Files

class ShortcutFilesTest {
    private val persona = VitaApp("PCSE00120", "Persona 4 Golden", "shortcut-db")

    @Test fun theBundledListsLoad() {
        assertTrue(ShortcutData.vita().size > 3000)
        assertTrue(ShortcutData.ps4().size > 15000)
    }

    @Test fun vitaShortcutIsCreatedFoundAndRemoved() {
        val dir = Files.createTempDirectory("shortcuts")
        val file = ShortcutFiles.addVita(dir, persona, VitaShortcutFormat.Dpt)
        assertEquals("Persona 4 Golden.dpt", file.fileName.toString())
        assertEquals("[vita_game_id]PCSE00120", Files.readString(file))
        assertEquals(setOf("PCSE00120"), ShortcutFiles.existingVita(dir, VitaShortcutFormat.Dpt).keys)
        assertTrue(ShortcutFiles.existingVita(dir, VitaShortcutFormat.Psvita).isEmpty())
        ShortcutFiles.remove(dir, file)
        assertTrue(ShortcutFiles.existingVita(dir, VitaShortcutFormat.Dpt).isEmpty())
    }

    @Test fun aSecondShortcutForTheSameGameIsRefused() {
        val dir = Files.createTempDirectory("shortcuts")
        ShortcutFiles.addVita(dir, persona, VitaShortcutFormat.Psvita)
        assertThrows(IllegalArgumentException::class.java) { ShortcutFiles.addVita(dir, persona, VitaShortcutFormat.Psvita) }
    }

    @Test fun aClashingNameFallsBackToTheIdAndNeverOverwrites() {
        val dir = Files.createTempDirectory("shortcuts")
        val other = dir.resolve("Persona 4 Golden.psvita"); Files.writeString(other, "my own notes")
        val file = ShortcutFiles.addVita(dir, persona, VitaShortcutFormat.Psvita)
        assertEquals("Persona 4 Golden [PCSE00120].psvita", file.fileName.toString())
        assertEquals("my own notes", Files.readString(other))
    }

    @Test fun ps4ShortcutRoundTripAndManualEntryRules() {
        val dir = Files.createTempDirectory("shortcuts")
        val title = Ps4Title("CUSA03173", "US", "Bloodborne")
        val file = ShortcutFiles.addPs4(dir, title)
        assertEquals("[ps4_game_id]CUSA03173", Files.readString(file))
        assertEquals(setOf("CUSA03173"), ShortcutFiles.existingPs4(dir).keys)
        assertThrows(IllegalArgumentException::class.java) { ShortcutFiles.addPs4(dir, title) }
        ShortcutFiles.remove(dir, file)
        assertFalse(Files.exists(file))
        assertThrows(IllegalArgumentException::class.java) { Ps4Title("NOPE", "", "Bad id") }
    }

    @Test fun largeOrUnrelatedFilesAreNotTreatedAsShortcuts() {
        val dir = Files.createTempDirectory("shortcuts")
        Files.writeString(dir.resolve("big.dpt"), "[ps4_game_id]CUSA03173" + " ".repeat(5000))
        Files.writeString(dir.resolve("notes.dpt"), "hello")
        assertTrue(ShortcutFiles.existingPs4(dir).isEmpty())
    }

    @Test fun removeRefusesAFileOutsideTheFolder() {
        val dir = Files.createTempDirectory("shortcuts")
        val elsewhere = Files.createTempFile("elsewhere", ".dpt")
        assertThrows(IllegalArgumentException::class.java) { ShortcutFiles.remove(dir, elsewhere) }
        assertTrue(Files.exists(elsewhere))
    }
}
