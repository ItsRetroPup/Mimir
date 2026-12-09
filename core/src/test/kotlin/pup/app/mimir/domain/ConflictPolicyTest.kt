package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ConflictPolicyTest {
    @Test fun filesKeepTheirExtension() {
        assertEquals("Game (2).chd", ConflictPolicy.keepBothName("Game.chd", false) { false })
    }
    @Test fun numbersCountUpPastTakenNames() {
        val taken = setOf("Game (2).chd", "Game (3).chd")
        assertEquals("Game (4).chd", ConflictPolicy.keepBothName("Game.chd", false) { it in taken })
    }
    @Test fun foldersGetTheNumberAtTheEnd() {
        assertEquals("Game v1.2 (2)", ConflictPolicy.keepBothName("Game v1.2", true) { false })
    }
    @Test fun hiddenStyleNamesAreNotSplit() {
        assertEquals(".hidden (2)", ConflictPolicy.keepBothName(".hidden", false) { false })
    }
}
