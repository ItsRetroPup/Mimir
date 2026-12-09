package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class OutputTemplateTest {
    private fun render(t: String, relative: List<String> = listOf("PS1", "RPG")) = OutputTemplate.render(t, "Game", "chd", "RPG", relative)

    @Test fun everyExampleIsValidAndRendersWhatItPromises() {
        OutputTemplate.examples.forEach { assertNull(it.second, OutputTemplate.problem(it.second)) }
        assertEquals("PS1/RPG/Game.chd", render("{relative}/{name}.{ext}"))
        assertEquals("Game.chd", render("{name}.{ext}"))
        assertEquals("Game/Game.chd", render("{name}/{name}.{ext}"))
        assertEquals("chd/Game.chd", render("{ext}/{name}.{ext}"))
        assertEquals("RPG/Game.chd", render("{folder}/{name}.{ext}"))
        assertEquals("Game.chd", render("{relative}/{name}.{ext}", emptyList()))
    }

    @Test fun refusesPatternsThatCouldEscapeOrAreBroken() {
        listOf("/etc/{name}.{ext}", "C:\\x\\{name}.{ext}", "../{name}.{ext}", "{relative}/../{name}.{ext}", "{nope}/{name}.{ext}", "{name", "folder/readme.txt", "{ext}/").forEach {
            assertNotNull(it, OutputTemplate.problem(it)); assertThrows(IllegalArgumentException::class.java) { render(it) }
        }
    }

    @Test fun oddCharactersInNamesAreReplaced() {
        assertEquals("Game_ part 2_.chd", OutputTemplate.render("{name}.{ext}", "Game: part 2?", "chd", "", emptyList()))
        // A name that tries ../ cannot add a folder level; the slash is just another bad character for a file name.
        assertEquals("a_b.chd", OutputTemplate.render("{name}.{ext}", "a\\b", "chd", "", emptyList()))
    }

    @Test fun relativeFoldersCannotCarryDotDot() {
        assertEquals("ok/Game.chd", render("{relative}/{name}.{ext}", listOf("..", "ok")))
    }

    @Test fun backslashesInThePatternWorkLikeSlashes() {
        assertEquals("chd/Game.chd", render("{ext}\\{name}.{ext}"))
    }
}
