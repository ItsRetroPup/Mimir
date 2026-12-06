package pup.app.mimir.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenameStrategyTest {
    @Test fun sameFolderNameChangeIsARename() {
        assertTrue(RenameStrategy.isSameFolderRename("gba/a.gba", "gba/b.gba"))
        assertTrue(RenameStrategy.isSameFolderRename("a.bin", "b.bin"))
    }

    @Test fun movingBetweenFoldersIsNotARename() {
        assertFalse(RenameStrategy.isSameFolderRename("a.gba", "gba/a.gba"))
        assertFalse(RenameStrategy.isSameFolderRename("gba/a.gba", "snes/a.gba"))
        assertFalse(RenameStrategy.isSameFolderRename("gba/a.gba", "gba/sub/a.gba"))
    }

    @Test fun unchangedOrEmptyNameIsNotARename() {
        assertFalse(RenameStrategy.isSameFolderRename("gba/a.gba", "gba/a.gba"))
        assertFalse(RenameStrategy.isSameFolderRename("gba/a.gba", "gba/"))
    }

    @Test fun differentlyCasedFolderIsNotARename() {
        assertFalse(RenameStrategy.isSameFolderRename("GBA/a.gba", "gba/b.gba"))
    }
}
