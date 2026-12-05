package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class Ps4CatalogTest {
    @Test fun handlesQuotedCommasQuotesAndUnicode() {
        val titles = Ps4Catalog.read("Title ID,Region,name_default\r\nCUSA00001,EU,\"Game, \"\"Deluxe\"\"\"\r\nCUSA00002,JP,日本語")
        assertEquals("Game, \"Deluxe\"", titles[0].title)
        assertEquals("日本語", titles[1].title)
        assertEquals("[ps4_game_id]CUSA00001", titles[0].contents)
    }
    @Test fun distinctRegionalShortcutsHaveDistinctSafeNames() {
        val title = Ps4Title("CUSA03173", "EU", "Game/Title: Deluxe")
        assertEquals("Game Title Deluxe [CUSA03173].dpt", title.fileName)
        assertNotEquals(title.fileName, title.copy(id = "CUSA03174").fileName)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidManualId() { Ps4Title("CUSA123", "", "Game") }
}
