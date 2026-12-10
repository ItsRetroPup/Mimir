package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class DatRenameTest {
    private fun verified(path: String, game: String) = DatCheckRow(path, DatStatus.Verified, game, "GBA", "")

    @Test fun planKeepsFolderAndExtensionAndSkipsCorrectNames() {
        val plan = RenamePlanner.plan(listOf(verified("gba/wrong.GBA", "Game (USA)"), verified("Game2 (USA).gba", "Game2 (USA)")))
        assertEquals(listOf(PlannedRename("gba/wrong.GBA", "gba/Game (USA).GBA")), plan.renames)
        assertEquals(1, plan.alreadyCorrect)
    }

    @Test fun twoFilesWantingTheSameNameOnlyOneIsRenamed() {
        val plan = RenamePlanner.plan(listOf(verified("a.gba", "Game (USA)"), verified("b.gba", "Game (USA)")))
        assertEquals(1, plan.renames.size)
        assertEquals(1, plan.skipped.size)
    }

    @Test fun anExistingFileWithTheTargetNameBlocksTheRename() {
        val plan = RenamePlanner.plan(listOf(verified("a.gba", "Game (USA)")), setOf("a.gba", "game (usa).gba"))
        assertTrue(plan.renames.isEmpty()); assertEquals(1, plan.skipped.size)
    }

    @Test fun unsafeCharactersInTheOfficialNameAreCleaned() {
        val plan = RenamePlanner.plan(listOf(verified("a.gba", "Game: The \"Sequel\"")))
        assertEquals("Game The Sequel.gba", plan.renames.single().to)
    }

    @Test fun renameThenUndoRestoresEverything() {
        val root = Files.createTempDirectory("rename-test")
        Files.createDirectories(root.resolve("gba"))
        Files.writeString(root.resolve("gba/old.gba"), "data")
        val plan = RenamePlan(listOf(PlannedRename("gba/old.gba", "gba/Official (USA).gba")), emptyList(), 0)
        val journal = Files.createTempDirectory("journal").resolve("j.jsonl")
        val outcome = FileRenamer.apply(root, plan, journal, "now", StopToken())
        assertEquals(1, outcome.renamed)
        assertTrue(Files.exists(root.resolve("gba/Official (USA).gba"))); assertFalse(Files.exists(root.resolve("gba/old.gba")))
        assertEquals(1, FileRenamer.journalSize(journal))
        val undo = FileRenamer.undo(journal)
        assertEquals(1, undo.restored)
        assertEquals("data", Files.readString(root.resolve("gba/old.gba")))
        assertFalse(Files.exists(journal))
    }

    @Test fun neverOverwritesAnExistingFile() {
        val root = Files.createTempDirectory("rename-test")
        Files.writeString(root.resolve("a.gba"), "A"); Files.writeString(root.resolve("B.gba"), "B")
        val journal = Files.createTempDirectory("journal").resolve("j.jsonl")
        val outcome = FileRenamer.apply(root, RenamePlan(listOf(PlannedRename("a.gba", "B.gba")), emptyList(), 0), journal, "now", StopToken())
        assertEquals(0, outcome.renamed); assertEquals(1, outcome.failed.size)
        assertEquals("B", Files.readString(root.resolve("B.gba"))); assertEquals("A", Files.readString(root.resolve("a.gba")))
    }

    @Test fun capitalOnlyChangeWorks() {
        val root = Files.createTempDirectory("rename-test")
        Files.writeString(root.resolve("game.gba"), "A")
        val journal = Files.createTempDirectory("journal").resolve("j.jsonl")
        val outcome = FileRenamer.apply(root, RenamePlan(listOf(PlannedRename("game.gba", "Game.gba")), emptyList(), 0), journal, "now", StopToken())
        assertEquals(1, outcome.renamed)
        assertTrue(Files.list(root).use { s -> s.map { it.fileName.toString() }.toList() }.contains("Game.gba"))
    }

    @Test fun pathsOutsideTheFolderAreRefused() {
        val root = Files.createTempDirectory("rename-test")
        val journal = Files.createTempDirectory("journal").resolve("j.jsonl")
        val outcome = FileRenamer.apply(root, RenamePlan(listOf(PlannedRename("../x.gba", "../y.gba")), emptyList(), 0), journal, "now", StopToken())
        assertEquals(0, outcome.renamed)
    }
}
