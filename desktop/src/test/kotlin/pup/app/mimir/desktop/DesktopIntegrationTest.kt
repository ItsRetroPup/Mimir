package pup.app.mimir.desktop

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import pup.app.mimir.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.nio.file.*
import java.util.zip.ZipFile

class DesktopIntegrationTest {
    @get:Rule val temp = TemporaryFolder()
    private fun dir() = temp.newFolder().toPath().toRealPath()
    private fun rom(root: Path, name: String = "Pokémon (日本).gba"): Path = Files.write(root.resolve(name), ByteArray(8192) { (it % 251).toByte() })
    private fun engine(root: Path) = ExecutionEngine(RuntimeBundle(root.resolve("missing-runtime")), AppStorage(root.resolve("state")))

    @Test fun titleKeysAreValidatedAndStoredPrivately() {
        val root = dir(); val storage = AppStorage(root.resolve("state"))
        val good = Files.writeString(root.resolve("titlekeys.txt"), "# comment\n${"a".repeat(32)}|${"b".repeat(32)}|Some Game\n")
        storage.importTitleKeys(good)
        assertEquals(Files.readString(good), Files.readString(storage.titleKeys))
        val bad = Files.writeString(root.resolve("bad.txt"), "${"a".repeat(32)}|short|Game\n")
        assertThrows(IllegalArgumentException::class.java) { storage.importTitleKeys(bad) }
        assertThrows(IllegalArgumentException::class.java) { storage.importTitleKeys(Files.write(root.resolve("empty.txt"), ByteArray(0))) }
        assertEquals(Files.readString(good), Files.readString(storage.titleKeys))
    }
    private fun chdFile(dir: Path, name: String, version: Int): Path {
        val bytes = ByteArray(124); "MComprHD".toByteArray().copyInto(bytes); bytes[15] = version.toByte()
        return Files.write(dir.resolve(name), bytes)
    }
    @Test fun upgradeOnlyPlansOldChdsAndKeepsThemApart() {
        val root = dir(); chdFile(root, "old.chd", 4); chdFile(root, "new.chd", 5); Files.writeString(root.resolve("fake.chd"), "not a chd")
        val items = LibraryScanner().scan(ScanOptions(DesktopTool.ChdUpgrade, root)).items
        assertEquals(listOf("old.chd"), items.map { it.title })
        assertTrue(items.single().target.contains("CHD v5"))
    }
    @Test fun chdExtractPlansAFolderNextToEachChdAndNeverDeletes() {
        val root = dir(); chdFile(root, "game.chd", 5)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.ChdExtract, root, deleteSource = true)).items.single()
        assertEquals(root.resolve("game").toString(), item.target)
        assertFalse(item.deleteSource)
    }
    @Test fun mergeJoinsTrackFilesIntoOneVerifiedBinAndKeepsOriginals() {
        val root = dir(); val sector = 2352
        val t1 = Files.write(root.resolve("G (Track 1).bin"), ByteArray(sector * 4) { 1 }); val t2 = Files.write(root.resolve("G (Track 2).bin"), ByteArray(sector * 2) { 2 })
        val cue = Files.writeString(root.resolve("G.cue"), "FILE \"G (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\nFILE \"G (Track 2).bin\" BINARY\n  TRACK 02 AUDIO\n    INDEX 01 00:00:00\n")
        Files.writeString(root.resolve("Single.cue"), "FILE \"S.bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n"); Files.write(root.resolve("S.bin"), ByteArray(sector))
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.ChdMerge, root, deleteSource = true)).items.single()
        assertEquals(root.resolve("G").toString(), item.target); assertFalse(item.deleteSource)
        engine(root).execute(item, StopToken()) { _, _ -> }
        assertEquals(ByteArray(sector * 4) { 1 }.toList() + ByteArray(sector * 2) { 2 }.toList(), Files.readAllBytes(root.resolve("G/G.bin")).toList())
        assertTrue(Files.readString(root.resolve("G/G.cue")).contains("INDEX 01 00:00:04")) // track 2 starts 4 sectors (4 frames) in
        assertTrue(Files.exists(cue) && Files.exists(t1) && Files.exists(t2))
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } } // never overwrites
    }
    @Test fun conflictPolicyDecidesWhatHappensToExistingOutputs() {
        val root = dir(); Files.write(root.resolve("Game.rvz"), ByteArray(64)); Files.write(root.resolve("Other.rvz"), ByteArray(64))
        Files.write(root.resolve("Game.iso"), ByteArray(8))
        fun scan(policy: ConflictPolicy) = LibraryScanner().scan(ScanOptions(DesktopTool.RvzRestore, root, conflictPolicy = policy))
        // Ask and Overwrite keep the existing output in the preview, marked by its stamp.
        assertNotNull(scan(ConflictPolicy.Ask).items.single { it.title == "Game.rvz" }.targetStamp)
        assertNotNull(scan(ConflictPolicy.Overwrite).items.single { it.title == "Game.rvz" }.targetStamp)
        // Skip leaves the game out and says why.
        val skipped = scan(ConflictPolicy.Skip)
        assertEquals(listOf("Other.rvz"), skipped.items.map { it.title }); assertTrue(skipped.notices.any { it.contains("Game.rvz") })
        // Keep both plans a numbered name and never touches the old file.
        val both = scan(ConflictPolicy.KeepBoth).items.single { it.title == "Game.rvz" }
        assertEquals(root.resolve("Game (2).iso").toString(), both.target); assertNull(both.targetStamp)
    }
    @Test fun keepBothNumbersExistingFoldersToo() {
        val root = dir(); chdFile(root, "game.chd", 5); Files.createDirectory(root.resolve("game"))
        assertTrue(LibraryScanner().scan(ScanOptions(DesktopTool.ChdExtract, root)).items.isEmpty())
        assertEquals(root.resolve("game (2)").toString(), LibraryScanner().scan(ScanOptions(DesktopTool.ChdExtract, root, conflictPolicy = ConflictPolicy.KeepBoth)).items.single().target)
    }
    @Test fun discImagesInsideAZipArePlannedAndOtherArchivesAreIgnored() {
        val root = dir(); val iso = ByteArray(4096) { 7 }
        fun zip(name: String, vararg files: Pair<String, ByteArray>) = java.util.zip.ZipOutputStream(Files.newOutputStream(root.resolve(name))).use { z -> files.forEach { (n, b) -> z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(b); z.closeEntry() } }
        zip("Game.zip", "Game.iso" to iso, "readme.txt" to byteArrayOf(1))
        zip("Cart.zip", "Cart.gba" to iso)
        zip("Twins.zip", "a.iso" to iso, "b.iso" to iso)
        val rvz = LibraryScanner().scan(ScanOptions(DesktopTool.Rvz, root))
        val item = rvz.items.single()
        assertEquals("Game.zip", item.title); assertEquals("Game.iso", item.archiveEntry); assertEquals(iso.size + 1L, item.unpackedBytes)
        assertEquals(root.resolve("Game.rvz").toString(), item.target)
        assertTrue(item.workspaceBytes > item.unpackedBytes)
        assertTrue(rvz.notices.any { it.contains("Twins.zip") })   // two images: refused, not guessed
        assertTrue(LibraryScanner().scan(ScanOptions(DesktopTool.Chd, root)).items.any { it.title == "Game.zip" })
    }
    @Test fun outputPatternsPlaceFilesInsideTheOutputFolderOnly() {
        val root = dir(); val out = dir(); Files.createDirectories(root.resolve("GC/Sub"))
        Files.write(root.resolve("GC/Sub/Game.rvz"), ByteArray(64))
        fun target(pattern: String, output: Path? = null) = LibraryScanner().scan(ScanOptions(DesktopTool.RvzRestore, root, output, outputTemplate = pattern)).items.single().target
        assertEquals(root.resolve("GC/Sub/Game.iso").toString(), target(""))                                // blank: unchanged behaviour
        assertEquals(out.resolve("GC/Sub/Game.iso").toString(), target(OutputTemplate.DEFAULT, out))      // the default pattern mirrors folders
        assertEquals(out.resolve("iso/Game.iso").toString(), target("{ext}/{name}.{ext}", out))
        assertEquals(root.resolve("Sub/Game/Game.iso").toString(), target("{folder}/{name}/{name}.{ext}"))   // no output folder: relative to the scanned folder
        assertThrows(IllegalArgumentException::class.java) { target("../{name}.{ext}", out) }
    }
    @Test fun sampleConversionsLeaveNoTraceAndMeasureTheRealRatio() {
        val root = dir()
        // Three real ROMs that compress well; the built-in zip tool needs no outside program.
        listOf("A.gba", "B.gba", "C.gba", "D.gba").forEachIndexed { i, name -> Files.write(root.resolve(name), ByteArray(40_000 + i * 10_000) { 0 }) }
        val storage = AppStorage(root.resolve("state"))
        val items = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items
        assertEquals(4, items.size)
        val samples = SavingsSampler.pick(items, 3)
        assertEquals(3, samples.size); assertTrue(samples.map { it.inputBytes }.toSet().size == 3)
        val (points, problems) = SavingsSampler.run(samples, ExecutionEngine(RuntimeBundle(root.resolve("runtime")), storage), storage.directory.resolve("estimate-tmp"), StopToken())
        assertTrue(problems.toString(), problems.isEmpty()); assertEquals(3, points.size)
        assertTrue(points.all { it.outputBytes in 1 until it.inputBytes })          // zeros compress hugely
        assertTrue(Files.list(root).use { s -> s.noneMatch { it.fileName.toString().endsWith(".zip") } })   // nothing written beside the originals
        assertTrue(Files.list(storage.directory.resolve("estimate-tmp")).use { it.count() } == 0L)           // scratch folders are removed
        val estimate = SavingsEstimate.from(points, items.sumOf { it.inputBytes })!!
        assertTrue(estimate.likelySavedBytes > 0)
    }
    @Test fun libraryListsGamesOnceWithTrackSizesAndSkipsOtherFiles() {
        val root = dir(); Files.createDirectories(root.resolve("PS1")); Files.createDirectories(root.resolve(".mimir-work")); Files.createDirectories(root.resolve("GBA"))
        Files.writeString(root.resolve("PS1/G.cue"), "FILE \"G (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\nFILE \"G (Track 2).bin\" BINARY\n  TRACK 02 AUDIO\n    INDEX 01 00:00:00\n")
        Files.write(root.resolve("PS1/G (Track 1).bin"), ByteArray(2352 * 3)); Files.write(root.resolve("PS1/G (Track 2).bin"), ByteArray(2352 * 2))
        Files.write(root.resolve("PS1/Other.chd"), ByteArray(100)); Files.write(root.resolve("PS1/cover.jpg"), ByteArray(10))
        Files.write(root.resolve("GBA/Cart.gba"), ByteArray(50)); Files.write(root.resolve(".mimir-work/tmp.iso"), ByteArray(10))
        val entries = LibraryIndex.scan(root, StopToken()).associateBy { it.path }
        assertEquals(setOf("PS1/G.cue", "PS1/Other.chd", "GBA/Cart.gba"), entries.keys)
        assertEquals(2352L * 5 + 0, entries.getValue("PS1/G.cue").sizeBytes - Files.size(root.resolve("PS1/G.cue")))   // tracks are folded into the one game
        assertEquals(LibraryState.Compressed, entries.getValue("PS1/Other.chd").state)
    }
    @Test fun scanCanBeLimitedToTheGamesChosenInTheLibrary() {
        val root = dir(); Files.write(root.resolve("A.rvz"), ByteArray(64)); Files.write(root.resolve("B.rvz"), ByteArray(64)); Files.write(root.resolve("C.rvz"), ByteArray(64))
        val chosen = setOf(root.resolve("A.rvz").toString(), root.resolve("C.rvz").toString())
        assertEquals(listOf("A.rvz", "C.rvz"), LibraryScanner().scan(ScanOptions(DesktopTool.RvzRestore, root, only = chosen)).items.map { it.title })
        assertEquals(3, LibraryScanner().scan(ScanOptions(DesktopTool.RvzRestore, root)).items.size)
    }
    @Test fun rvzRestorePlansAnIsoNextToEachRvz() {
        val root = dir(); Files.write(root.resolve("Game.rvz"), ByteArray(64)); Files.write(root.resolve("Other.iso"), ByteArray(64))
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.RvzRestore, root)).items.single()
        assertEquals(root.resolve("Game.iso").toString(), item.target)
        assertFalse(item.deleteSource)
    }
    @Test fun cartridgeImagesPairUpWithTheirCompressedForm() {
        val root = dir(); Files.write(root.resolve("Cart.xci"), ByteArray(64)); Files.write(root.resolve("Pack [0100000000000000].nsp"), ByteArray(64))
        val compress = LibraryScanner().scan(ScanOptions(DesktopTool.Nsz, root)).items.associate { it.title to Path.of(it.target).fileName.toString() }
        assertEquals("Cart.xcz", compress["Cart.xci"]); assertEquals("Pack [0100000000000000].nsz", compress["Pack [0100000000000000].nsp"])
        val back = dir(); Files.write(back.resolve("Cart.xcz"), ByteArray(64))
        assertEquals("Cart.xci", Path.of(LibraryScanner().scan(ScanOptions(DesktopTool.Nsp, back)).items.single().target).fileName.toString())
    }
    @Test fun zipRoundTripKeepsOriginal() {
        val root = dir(); val source = rom(root)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single()
        val bytes = engine(root).execute(item, StopToken()) { _, _ -> }
        assertTrue(bytes > 0); assertTrue(Files.exists(source))
        ZipFile(item.target).use { zip -> assertArrayEquals(Files.readAllBytes(source), zip.getInputStream(zip.entries().nextElement()).readBytes()) }
    }
    @Test fun sevenZipRoundTripCanDeleteVerifiedOriginal() {
        val root = dir(); val source = rom(root)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root, format = RomArchiveFormat.SevenZip, deleteSource = true)).items.single()
        engine(root).execute(item, StopToken()) { _, _ -> }
        assertFalse(Files.exists(source)); assertTrue(Files.exists(Path.of(item.target)))
    }
    @Test fun changedInputIsRejectedBeforeWriting() {
        val root = dir(); val source = rom(root)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single()
        Files.writeString(source, "changed")
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } }
        assertFalse(Files.exists(Path.of(item.target))); assertEquals("changed", Files.readString(source))
    }
    @Test fun outputAppearingAfterPreviewIsKept() {
        val root = dir(); rom(root)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single()
        val target = Path.of(item.target); Files.writeString(target, "existing output")
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } }
        assertEquals("existing output", Files.readString(target))
    }
    @Test fun overwriteMustMatchReviewedTarget() {
        val root = dir(); rom(root); val target = root.resolve("Pokémon (日本).zip"); Files.writeString(target, "old")
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single().copy(overwrite = true)
        Files.writeString(target, "changed since preview")
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } }
        assertEquals("changed since preview", Files.readString(target))
    }
    @Test fun corruptHistoryIsSetAsideInsteadOfCrashing() {
        val root = dir(); val storage = AppStorage(root.resolve("state"))
        Files.writeString(root.resolve("state/jobs.json"), "{ not valid json")
        assertTrue(storage.loadJobs().isEmpty())
        assertNotNull(storage.corruptHistory); assertTrue(Files.exists(storage.corruptHistory!!))
        assertFalse(Files.exists(root.resolve("state/jobs.json")))
    }
    @Test fun symlinkedFoldersInsideTheLibraryStillRejected() {
        val root = dir(); val real = Files.createDirectory(root.resolve("real")); Files.createSymbolicLink(root.resolve("link"), real)
        assertThrows(IllegalArgumentException::class.java) { SafeFiles.checked(root.resolve("link/game.gba")) }
    }
    @Test fun everyConverterToolHasARunner() {
        // The organiser, Verify and the two "extract" tools are handled by the engine itself; every other tool must be registered in ToolRunners.
        DesktopTool.entries.filter { it !in setOf(DesktopTool.Organizer, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.ChdExtract, DesktopTool.ChdMerge) }.forEach { assertNotNull(ToolRunners.forTool(it)) }
    }
    @Test fun switchCompressionOptionsTravelWithTheJob() {
        val root = dir(); Files.write(root.resolve("Game [0100000000000000].nsp"), ByteArray(4096))
        val options = NszOptions(mode = "solid", level = 10, blockExponent = 22, threads = 2, longDistance = true, fixPadding = true)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Nsz, root, nsz = options)).items.single()
        assertEquals(options, item.nsz)
        assertEquals(NszOptions(), LibraryScanner().scan(ScanOptions(DesktopTool.Nsz, root)).items.single().nsz)
    }
    @Test fun verifyJobsReadOnlyAndFindSwitchPackagesAtAnyDepth() {
        val root = dir(); Files.createDirectories(root.resolve("a/b"))
        Files.write(root.resolve("a/b/Game.nsz"), ByteArray(64)); Files.write(root.resolve("Other.nsp"), ByteArray(64)); Files.write(root.resolve("notes.txt"), ByteArray(8))
        val items = LibraryScanner().scan(ScanOptions(DesktopTool.Verify, root)).items
        assertEquals(setOf("Game.nsz", "Other.nsp"), items.map { it.title }.toSet())
        items.forEach { assertEquals(it.source, it.target); assertNull(it.targetStamp); assertFalse(it.deleteSource) }
    }
    @Test fun extractPreviewTargetsANewFolderAndSkipsExistingOnes() {
        val root = dir(); Files.write(root.resolve("Game.nsp"), ByteArray(64)); Files.write(root.resolve("Taken.nsz"), ByteArray(64))
        Files.createDirectory(root.resolve("Taken"))
        val preview = LibraryScanner().scan(ScanOptions(DesktopTool.Extract, root))
        assertEquals(listOf("Game.nsp"), preview.items.map { it.title })
        assertEquals(root.resolve("Game").toString(), preview.items.single().target)
        assertTrue(preview.notices.any { it.contains("Taken") && it.contains("already exists") })
    }
    @Test fun createPreviewPacksTheFilesInsideTheChosenFolderIntoOneNsp() {
        val root = dir(); val folder = Files.createDirectory(root.resolve("My Game"))
        Files.write(folder.resolve("a.nca"), ByteArray(16)); Files.write(folder.resolve("a.tik"), ByteArray(8)); Files.write(folder.resolve(".hidden"), ByteArray(1))
        Files.createDirectory(folder.resolve("nested"))
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Create, folder)).items.single()
        assertEquals(root.resolve("My Game.nsp").toString(), item.target)
        assertEquals(listOf("a.nca", "a.tik"), item.tracks.map { Path.of(it).fileName.toString() })
        assertFalse(item.deleteSource)
        assertThrows(IllegalArgumentException::class.java) { LibraryScanner().scan(ScanOptions(DesktopTool.Create, Files.createDirectory(root.resolve("empty")))) }
    }
    @Test fun cancellationKeepsSourceAndCleansWorkspace() {
        val root = dir(); val source = rom(root)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root, deleteSource = true)).items.single()
        val token = StopToken()
        assertThrows(WorkStopped::class.java) { engine(root).execute(item, token) { _, phase -> if (phase == "Archiving") token.cancelled = true } }
        assertTrue(Files.exists(source)); assertFalse(Files.exists(Path.of(item.target)))
        assertTrue(Files.list(root).use { it.noneMatch { p -> p.fileName.toString().startsWith(".mimir-") } })
    }
    @Test fun scansDoNotFollowSymlinks() {
        val root = dir(); val outside = rom(dir()); Files.createSymbolicLink(root.resolve("outside.gba"), outside)
        assertTrue(LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { SafeFiles.inside(root, "../escape") }
    }
    @Test fun cueReferencesCannotEscapeFolder() {
        val root = dir(); val cue = Files.writeString(root.resolve("disc.cue"), "FILE \"../other.bin\" BINARY\nTRACK 01 MODE1/2352")
        assertThrows(IllegalArgumentException::class.java) { descriptorTracks(cue) }
    }
    @Test fun sharedTracksDisableSourceDeletion() {
        val root = dir(); Files.write(root.resolve("shared.bin"), ByteArray(1024))
        for (name in listOf("first.cue", "second.cue")) Files.writeString(root.resolve(name), "FILE \"shared.bin\" BINARY\n TRACK 01 MODE1/2352")
        val items = LibraryScanner().scan(ScanOptions(DesktopTool.Chd, root, deleteSource = true)).items
        assertEquals(2, items.size); assertTrue(items.all { !it.deleteSource && it.warnings.isNotEmpty() })
    }
    @Test fun organiserWritesRelativePlaylists() {
        val root = dir(); rom(root, "Game (Disc 1).iso"); rom(root, "Game (Disc 2).iso")
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Organizer, root)).items.single()
        engine(root).execute(item, StopToken()) { _, _ -> }
        val playlist = Files.readString(Path.of(item.target))
        assertTrue(playlist.contains("Game (Disc 1).iso")); assertFalse(playlist.contains(root.toString()))
    }
    @Test fun organiserIncludesReferencedTracksAndSkipsSharedMoves() {
        val root = dir()
        Files.write(root.resolve("first.bin"), ByteArray(128)); Files.write(root.resolve("second.bin"), ByteArray(128))
        Files.writeString(root.resolve("Game (Disc 1).cue"), "FILE \"first.bin\" BINARY\n TRACK 01 MODE1/2352")
        Files.writeString(root.resolve("Game (Disc 2).cue"), "FILE \"second.bin\" BINARY\n TRACK 01 MODE1/2352")
        val other = Files.writeString(root.resolve("Other.cue"), "FILE \"first.bin\" BINARY\n TRACK 01 MODE1/2352")
        val blocked = LibraryScanner().scan(ScanOptions(DesktopTool.Organizer, root, preset = FrontendPreset.EsDe))
        assertTrue(blocked.items.isEmpty()); assertTrue(blocked.notices.any { it.contains("shared") })
        Files.delete(other)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Organizer, root, preset = FrontendPreset.EsDe)).items.single()
        engine(root).execute(item, StopToken()) { _, _ -> }
        assertTrue(Files.exists(root.resolve("Game.m3u/first.bin")))
        assertTrue(Files.exists(root.resolve("Game.m3u/second.bin")))
        assertTrue(Files.readString(Path.of(item.target)).contains("Game (Disc 1).cue"))
    }
    @Test fun organiserRollsBackEarlierActionsAfterConflict() {
        val root = dir(); val source = rom(root, "source.iso"); val moved = root.resolve("moved.iso"); val conflict = Files.writeString(root.resolve("existing.m3u"), "keep")
        val item = WorkItem(tool = DesktopTool.Organizer, title = "Rollback", source = root.toString(), target = conflict.toString(),
            stamps = mapOf(source.toString() to SafeFiles.stamp(source)), actions = listOf(Action("move", source.toString(), moved.toString()), Action("write", target = conflict.toString(), text = "new")))
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } }
        assertTrue(Files.exists(source)); assertFalse(Files.exists(moved)); assertEquals("keep", Files.readString(conflict))
    }
    @Test fun organiserCanSweepAGameThatAlreadyHasAPlaylistIntoAFolder() {
        val root = dir(); rom(root, "Game (Disc 1).iso"); rom(root, "Game (Disc 2).iso")
        Files.writeString(root.resolve("Game.m3u"), "Game (Disc 1).iso\nGame (Disc 2).iso\n")
        val untouched = LibraryScanner().scan(ScanOptions(DesktopTool.Organizer, root, preset = FrontendPreset.EsDe))
        assertTrue(untouched.items.isEmpty())
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Organizer, root, preset = FrontendPreset.EsDe, replacePlaylists = true)).items.single()
        engine(root).execute(item, StopToken()) { _, _ -> }
        assertTrue(Files.isDirectory(root.resolve("Game.m3u")))
        assertTrue(Files.exists(root.resolve("Game.m3u/Game (Disc 1).iso")))
        assertTrue(Files.readString(root.resolve("Game.m3u/Game.m3u")).contains("Game (Disc 2).iso"))
        assertFalse(Files.exists(root.resolve("Game.m3u.mimir-old")))
    }
    @Test fun sweepingAnExistingPlaylistRestoresItWhenALaterStepFails() {
        val root = dir(); rom(root, "Game (Disc 1).iso"); rom(root, "Game (Disc 2).iso")
        val original = "Game (Disc 1).iso\nGame (Disc 2).iso\n"; Files.writeString(root.resolve("Game.m3u"), original)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Organizer, root, preset = FrontendPreset.DiscFolder, replacePlaylists = true)).items.single()
        Files.createDirectory(root.resolve("Game")) // appears after the preview, so the second step must fail
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } }
        assertEquals(original, Files.readString(root.resolve("Game.m3u")))
        assertFalse(Files.exists(root.resolve("Game.m3u.mimir-old")))
        assertTrue(Files.exists(root.resolve("Game (Disc 1).iso")))
    }
    @Test fun patchWritesNewCopy() {
        val root = dir(); val source = Files.write(root.resolve("Game.gba"), byteArrayOf(1, 2, 3))
        val patch = Files.write(root.resolve("Hack.ips"), "PATCH".toByteArray() + byteArrayOf(0,0,1,0,1,9) + "EOF".toByteArray())
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Patch, source, patch = patch)).items.single()
        engine(root).execute(item, StopToken()) { _, _ -> }
        assertArrayEquals(byteArrayOf(1,9,3), Files.readAllBytes(Path.of(item.target))); assertArrayEquals(byteArrayOf(1,2,3), Files.readAllBytes(source))
    }
    @Test fun interruptedJobsDoNotAutomaticallyRestart() {
        val root = dir(); val storage = AppStorage(root)
        val item = WorkItem(tool = DesktopTool.Archive, title = "Test", source = "source", target = "target", stamps = emptyMap())
        storage.saveJobs(listOf(JobRecord(item, JobStatus.Running), JobRecord(item.copy(id = "other"), JobStatus.Queued)))
        assertTrue(storage.loadJobs().all { it.status == JobStatus.Interrupted })
    }
    @Test fun queueCompletesBuiltInJobsAndRejectsOverlap() = runBlocking {
        val root = dir(); rom(root)
        val storage = AppStorage(root.resolve("state")); val queue = WorkQueue(storage, ExecutionEngine(RuntimeBundle(root.resolve("runtime")), storage))
        try {
            val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single()
            assertThrows(IllegalArgumentException::class.java) { runBlocking { queue.enqueue(listOf(item, item.copy(id = "duplicate"))) } }
            assertTrue(queue.jobs.value.isEmpty())
            queue.enqueue(listOf(item))
            val finished = withTimeout(10000) { queue.jobs.first { it.any { j -> j.status == JobStatus.Completed || j.status == JobStatus.Failed } } }.single()
            assertEquals(finished.message, JobStatus.Completed, finished.status)
        } finally { queue.close() }
    }
    @Test fun lifetimeStatsSurviveClearingHistory() = runBlocking {
        val root = dir(); rom(root)
        val storage = AppStorage(root.resolve("state")); val queue = WorkQueue(storage, ExecutionEngine(RuntimeBundle(root.resolve("runtime")), storage))
        try {
            queue.enqueue(listOf(LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single()))
            withTimeout(10000) { queue.stats.first { it.totalGames == 1 } }
            queue.clearFinished()
            assertTrue(queue.jobs.value.isEmpty()); assertEquals(1, queue.stats.value.totalGames)
            assertEquals(1, AppStorage(root.resolve("state")).loadStats().totalGames)
            queue.resetStats()
            assertEquals(0, queue.stats.value.totalGames)
        } finally { queue.close() }
    }
    @Test fun startupSweepRemovesLeftoverWorkFoldersOfInterruptedJobs() {
        val root = dir(); rom(root)
        val storage = AppStorage(root.resolve("state"))
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Archive, root)).items.single()
        storage.saveJobs(listOf(JobRecord(item, status = JobStatus.Running)))
        val leftover = Files.createDirectory(root.resolve(".mimir-crashed")); Files.writeString(leftover.resolve("partial.zip"), "partial")
        val unrelated = Files.createDirectory(root.resolve("My Folder"))
        val queue = WorkQueue(storage, ExecutionEngine(RuntimeBundle(root.resolve("runtime")), storage))
        try {
            assertEquals(1, queue.sweepLeftovers())
            assertFalse(Files.exists(leftover)); assertTrue(Files.exists(unrelated))
        } finally { queue.close() }
    }
    @Test fun missingBackendDoesNotTouchInput() {
        val root = dir(); val source = rom(root, "disc.iso")
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Rvz, root)).items.single()
        assertThrows(IllegalArgumentException::class.java) { engine(root).execute(item, StopToken()) { _, _ -> } }
        assertTrue(Files.exists(source)); assertFalse(Files.exists(Path.of(item.target)))
    }
    @Test fun runtimePathsAreAbsoluteForDevelopmentBundles() {
        val runtime = RuntimeBundle(Path.of("runtime/bundles", RuntimeBundle.platform()))
        assertTrue(runtime.root.isAbsolute)
        assertTrue(runtime.required(DesktopTool.Nsz).all { it.isAbsolute && it.startsWith(runtime.root) })
    }
    @Test fun runtimeManifestRejectsTampering() {
        val root = dir(); val bin = Files.createDirectories(root.resolve("bin")); val exe = Files.writeString(bin.resolve(if (System.getProperty("os.name").contains("Windows")) "chdman.exe" else "chdman"), "binary")
        val relative = root.relativize(exe).toString().replace('\\', '/')
        Files.writeString(root.resolve("manifest.json"), """{"schema":1,"platform":"${RuntimeBundle.platform()}","files":{"$relative":"bad-hash"}}""")
        assertThrows(IllegalArgumentException::class.java) { RuntimeBundle(root).validate(DesktopTool.Chd, StopToken()) }
    }
    @Test fun xboxConversionWritesSeparateVerifiedImage() {
        val root = dir(); val source = root.resolve("Synthetic.iso")
        val partition = Xiso.REDUMP_PARTITION_OFFSETS.last()
        fun put32(bytes: ByteArray, offset: Int, value: Int) { repeat(4) { bytes[offset + it] = (value ushr (8 * it)).toByte() } }
        java.io.RandomAccessFile(source.toFile(), "rw").use { file ->
            file.setLength(partition + 510 * 2048)
            val header = ByteArray(2048); val magic = "MICROSOFT*XBOX*MEDIA".toByteArray()
            magic.copyInto(header); magic.copyInto(header, 0x7EC); put32(header, 20, 300); put32(header, 24, 2048)
            file.seek(partition + 32 * 2048); file.write(header)
            val table = ByteArray(2048); put32(table, 4, 500); put32(table, 8, 4096)
            val name = "default.xbe".toByteArray(); table[13] = name.size.toByte(); name.copyInto(table, 14)
            file.seek(partition + 300 * 2048); file.write(table)
            file.seek(partition + 500 * 2048); file.write(ByteArray(4096) { (it % 251).toByte() })
        }
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Xiso, root)).items.single()
        engine(root).execute(item, StopToken()) { _, _ -> }
        assertEquals(root.resolve("XISO/Synthetic.iso"), Path.of(item.target))
        assertTrue(Files.exists(source)); assertTrue(Files.size(Path.of(item.target)) < Files.size(source))
        assertTrue(LibraryScanner().scan(ScanOptions(DesktopTool.Xiso, root.resolve("XISO"))).items.isEmpty())
    }
    @Test fun bundledAzaharRoundTripsSyntheticDecryptedCartridge() {
        val bundle = System.getenv("MIMIR_TEST_RUNTIME")
        org.junit.Assume.assumeTrue("Set MIMIR_TEST_RUNTIME to enable bundled converters", bundle != null)
        val root = dir(); val bytes = ByteArray(1024 * 1024)
        fun put32(offset: Int, value: Int) { repeat(4) { bytes[offset + it] = (value ushr (8 * it)).toByte() } }
        "NCSD".toByteArray().copyInto(bytes, 0x100); put32(0x104, bytes.size / 512)
        put32(0x120, 1); put32(0x124, bytes.size / 512 - 1)
        "NCCH".toByteArray().copyInto(bytes, 0x300); put32(0x304, bytes.size / 512 - 1); bytes[0x38F] = 4
        val source = Files.write(root.resolve("Synthetic.3ds"), bytes)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Zcci, root)).items.single()
        ExecutionEngine(RuntimeBundle(Path.of(bundle!!)), AppStorage(root.resolve("state"))).execute(item, StopToken()) { _, _ -> }
        assertTrue(Files.exists(source)); assertTrue(Files.size(Path.of(item.target)) > 0)
    }
    @Test fun bundledDolphinRoundTripsSyntheticGameCubeImage() {
        val bundle = System.getenv("MIMIR_TEST_RUNTIME")
        org.junit.Assume.assumeTrue("Set MIMIR_TEST_RUNTIME to enable bundled converters", bundle != null)
        org.junit.Assume.assumeTrue("This bundle has no dolphin-tool (Windows)", Files.isRegularFile(RuntimeBundle(Path.of(bundle!!)).executable("dolphin-tool")))
        val root = dir(); val bytes = ByteArray(1024 * 1024)
        "MIMIR0".toByteArray().copyInto(bytes)
        byteArrayOf(0xC2.toByte(), 0x33, 0x9F.toByte(), 0x3D).copyInto(bytes, 0x1C)
        fun put32be(offset: Int, value: Int) { repeat(4) { bytes[offset + it] = (value ushr (24 - 8 * it)).toByte() } }
        put32be(0x424, 0x8000); put32be(0x428, 12); put32be(0x42C, 12)
        bytes[0x8000] = 1; put32be(0x8008, 1)
        for (index in 0x10000 until bytes.size) bytes[index] = (index % 251).toByte()
        val source = Files.write(root.resolve("Synthetic.iso"), bytes)
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Rvz, root)).items.single()
        ExecutionEngine(RuntimeBundle(Path.of(bundle!!)), AppStorage(root.resolve("state"))).execute(item, StopToken()) { _, _ -> }
        assertTrue(Files.exists(source)); assertTrue(Files.size(Path.of(item.target)) > 0)
        // Android checks an RVZ this way (OutputChecks.sha1In): the SHA-1 DolphinTool prints must be the original ISO's.
        val printed = ProcessRunner().run(listOf(RuntimeBundle(Path.of(bundle)).executable("dolphin-tool").toString(), "verify", "-i", item.target, "-a", "sha1"), root, StopToken(), { _, _ -> })
        val expected = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        assertTrue(printed, printed.lines().any { it.trim().equals(expected, true) })
    }
    @Test fun installedChdmanConvertsAndVerifiesDvd() {
        val executable = System.getenv("MIMIR_TEST_CHDMAN")
        org.junit.Assume.assumeTrue("Set MIMIR_TEST_CHDMAN to enable the real backend test", executable != null)
        val root = dir(); val runtimeRoot = root.resolve("runtime"); Files.createDirectories(runtimeRoot.resolve("bin"))
        val binaryName = if (System.getProperty("os.name").contains("Windows")) "chdman.exe" else "chdman"
        val binary = Files.copy(Path.of(executable!!), runtimeRoot.resolve("bin/$binaryName")); binary.toFile().setExecutable(true)
        val hash = SafeFiles.digest(binary, StopToken())
        Files.writeString(runtimeRoot.resolve("manifest.json"), """{"schema":1,"platform":"${RuntimeBundle.platform()}","files":{"bin/$binaryName":"$hash"}}""")
        val source = Files.write(root.resolve("Synthetic.iso"), ByteArray(2048 * 64) { (it % 251).toByte() })
        val item = LibraryScanner().scan(ScanOptions(DesktopTool.Chd, root, chdSystem = ChdSystem.PlayStation2)).items.single()
        val engine = ExecutionEngine(RuntimeBundle(runtimeRoot), AppStorage(root.resolve("state")))
        engine.execute(item, StopToken()) { _, _ -> }
        assertTrue(Files.exists(source)); assertTrue(Files.size(Path.of(item.target)) > 0)
    }
    @Test fun updatesCompareVersionsNumerically() {
        assertTrue(Updates.newer("0.10.0", "0.9.0")); assertFalse(Updates.newer("0.1.0", "0.1.0")); assertFalse(Updates.newer("0.2.0-beta", "0.1.0"))
        assertTrue(Updates.isInstaller("Mimir-1.5.0-linux-x64.tar.gz", "linux-x64"))
        assertFalse(Updates.isInstaller("source-linux-x64-chdman-ecf0add.tar.gz", "linux-x64"))
    }
}
