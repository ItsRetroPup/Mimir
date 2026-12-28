package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutCatalogsTest {
    private val tsv = "Persona 4 Golden (USA)\tPCSE00120\n\nbroken line\n\tPCSE99999\nTearaway (Europe)\tPCSF00007\n"

    @Test fun vitaCatalogKeepsGoodRowsAndSkipsBadOnes() {
        val apps = VitaCatalog.parse(tsv)
        assertEquals(listOf("PCSE00120", "PCSF00007"), apps.map { it.titleId })
        assertEquals("Persona 4 Golden (USA)", apps[0].title)
    }

    @Test fun vitaSearchMatchesTitleOrIdAndBlankFindsNothing() {
        val apps = VitaCatalog.parse(tsv)
        assertEquals(listOf("PCSF00007"), VitaCatalog.search(apps, "tearaway").map { it.titleId })
        assertEquals(listOf("PCSE00120"), VitaCatalog.search(apps, " pcse0012 ").map { it.titleId })
        assertEquals(emptyList<VitaApp>(), VitaCatalog.search(apps, "  "))
        assertEquals(1, VitaCatalog.search(apps, "(", limit = 1).size)
    }

    @Test fun vitaShortcutContentsAreReadPerFormat() {
        assertEquals("PCSE00120", VitaCatalog.idFromShortcut(VitaShortcutFormat.Psvita, "PCSE00120\n"))
        assertEquals("PCSE00120", VitaCatalog.idFromShortcut(VitaShortcutFormat.Dpt, "[vita_game_id]PCSE00120"))
        assertNull(VitaCatalog.idFromShortcut(VitaShortcutFormat.Dpt, "PCSE00120"))
        assertNull(VitaCatalog.idFromShortcut(VitaShortcutFormat.Psvita, "not an id"))
        assertNull(VitaCatalog.idFromShortcut(VitaShortcutFormat.Psvita, "[ps4_game_id]CUSA03173"))
    }

    @Test fun ps4ShortcutIdIsReadAndSearchWorks() {
        assertEquals("CUSA03173", Ps4Shortcuts.idFromShortcut("[ps4_game_id]CUSA03173\n"))
        assertNull(Ps4Shortcuts.idFromShortcut("[vita_game_id]PCSE00120"))
        val titles = listOf(Ps4Title("CUSA03173", "US", "Bloodborne"), Ps4Title("CUSA00001", "EU", "Other"))
        assertEquals(listOf("CUSA03173"), Ps4Shortcuts.search(titles, "blood").map { it.id })
        assertEquals(listOf("CUSA00001"), Ps4Shortcuts.search(titles, "cusa00001").map { it.id })
        assertEquals(emptyList<Ps4Title>(), Ps4Shortcuts.search(titles, ""))
    }
}
