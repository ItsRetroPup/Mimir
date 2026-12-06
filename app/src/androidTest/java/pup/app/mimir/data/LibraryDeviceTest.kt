@file:Suppress("DEPRECATION")
package pup.app.mimir.data

import android.provider.DocumentsContract
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import androidx.documentfile.provider.DocumentFile
import pup.app.mimir.domain.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LibraryDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext
    private val root get() = File(app.cacheDir, "saf-fixtures")
    private val uri get() = DocumentsContract.buildTreeDocumentUri("${app.packageName}.fixtures", "root")
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun cleanUp() {
        LibraryRepository(app).catalogues().filter { it.catalogue.source == "device fixture" }.forEach { LibraryRepository(app).removeDat(it.file) }
        root.deleteRecursively()
        File(app.cacheDir, "nsz-fixtures").deleteRecursively()
    }
    private fun write(path: String, text: String) { File(root, path).apply { parentFile?.mkdirs(); writeText(text) } }
    @Test fun testDatImportOrganiseAndPlaylistReferencesThroughSaf() {
        write("old/bad.gb", "hello")
        write("lists/Game.m3u", "../old/bad.gb\r\n")
        val hash = "hello".byteInputStream().use { RomFingerprint.read(it) }
        val dat = """<!DOCTYPE datafile SYSTEM "http://invalid.test/dat.dtd"><datafile><header><name>Nintendo - Game Boy (Mimir test fixture)</name><version>fixture</version></header><game name="Game (USA)"><rom name="Game (USA).gb" size="5" sha1="${hash.sha1}"/></game></datafile>"""
        val repository = LibraryRepository(app)
        repository.saveDat(dat.toByteArray(), "device fixture")
        val catalogue = DatXml.read(dat.byteInputStream(), "fixture")
        val scan = repository.scan(uri, false, true, {}, {})
        val game = scan.games.first { it.path == "old/bad.gb" }
        val change = requireNotNull(LibraryNaming.rename(DatMatcher(listOf(catalogue)).match(game), true, true))
        assertEquals(1, repository.applyRenames(uri, scan, listOf(change), {}))
        assertEquals("hello", File(root, "gb/Game (USA).gb").readText())
        assertFalse(File(root, "old/bad.gb").exists())
        assertEquals("../gb/Game (USA).gb\r\n", File(root, "lists/Game.m3u").readText())
    }
    @Test fun testZipAndRawDuplicatesUseUncompressedBytes() {
        write("Game.gb", "hello")
        ZipOutputStream(File(root, "Copy.zip").outputStream()).use { zip -> zip.putNextEntry(ZipEntry("Other.gb")); zip.write("hello".toByteArray()); zip.closeEntry() }
        val repository = LibraryRepository(app)
        val scan = repository.scan(uri, false, true, {}, {})
        assertEquals(1, DuplicateDetector.groups(scan.games).size)
        write("list.m3u", "Copy.zip\n")
        val fresh = repository.scan(uri, false, true, {}, {})
        assertEquals(1, repository.cleanDuplicates(uri, fresh, mapOf("Copy.zip" to "Game.gb"), null, {}))
        assertFalse(File(root, "Copy.zip").exists())
        assertTrue(File(root, "Game.gb").exists())
        assertEquals("Game.gb\n", File(root, "list.m3u").readText())
    }
    @Test fun testSharedTrackSurvivesDuplicateDiscCleanup() {
        write("a.cue", "FILE \"shared.bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n")
        write("b.cue", File(root, "a.cue").readText())
        write("shared.bin", "track content")
        val repository = LibraryRepository(app)
        val scan = repository.scan(uri, false, true, {}, {})
        assertEquals(1, DuplicateDetector.groups(scan.games).size)
        repository.cleanDuplicates(uri, scan, mapOf("b.cue" to "a.cue"), null, {})
        assertTrue(File(root, "a.cue").exists())
        assertTrue(File(root, "shared.bin").exists())
        assertFalse(File(root, "b.cue").exists())
    }
    @Test fun testCacheInvalidatesWhenFileChanges() {
        write("Game.gb", "hello")
        val repository = LibraryRepository(app)
        val first = repository.scan(uri, false, false, {}, {}).games.single().contents.single().hash
        val cached = repository.scan(uri, false, false, {}, {}).games.single().contents.single().hash
        assertEquals(first, cached)
        write("Game.gb", "changed content")
        val changed = repository.scan(uri, false, false, {}, {}).games.single().contents.single().hash
        assertFalse(first == changed)
    }
    @Test fun testBundledPs4CatalogueLoadsWithoutMalformedRows() {
        val titles = app.assets.open("ps4_titles.csv").bufferedReader().use { Ps4Catalog.read(it.readText()) }
        assertEquals(16036, titles.size)
        assertTrue(titles.any { it.id == "CUSA03173" })
    }
    @Test fun testReviewMoveCopiesSharedTracksButKeepsSourceTrack() {
        write("library/a.cue", "FILE \"shared.bin\" BINARY\n")
        write("library/b.cue", "FILE \"shared.bin\" BINARY\n")
        write("library/shared.bin", "track")
        File(root, "review").mkdirs()
        val input = DocumentsContract.buildTreeDocumentUri("${app.packageName}.fixtures", "root/library")
        val output = DocumentsContract.buildTreeDocumentUri("${app.packageName}.fixtures", "root/review")
        val repository = LibraryRepository(app)
        val scan = repository.scan(input, false, true, {}, {})
        repository.cleanDuplicates(input, scan, mapOf("b.cue" to "a.cue"), output, {})
        assertTrue(File(root, "library/shared.bin").exists())
        assertFalse(File(root, "library/b.cue").exists())
        assertEquals("track", File(root, "review/shared.bin").readText())
        assertTrue(File(root, "review/b.cue").exists())
    }
    @Test fun testRenamingTrackUpdatesDescriptorThatAlreadyHasCanonicalName() {
        write("Game.cue", "FILE old.bin BINARY\r\n")
        write("old.bin", "track")
        val hash = "track".byteInputStream().use { RomFingerprint.read(it) }
        val catalogue = DatCatalogue("Sony - PlayStation", "fixture", "fixture", listOf(DatGame("Game", listOf(DatRom("Game.bin", 5, "", "", hash.sha1)))))
        val repository = LibraryRepository(app)
        val scan = repository.scan(uri, false, true, {}, {})
        val change = requireNotNull(LibraryNaming.rename(DatMatcher(listOf(catalogue)).match(scan.games.single()), false, true))
        repository.applyRenames(uri, scan, listOf(change), {})
        assertEquals("FILE \"Game.bin\" BINARY\r\n", File(root, "Game.cue").readText())
        assertFalse(File(root, "old.bin").exists())
    }
    @Test fun testZippedDiscMatchesRawTracksInDescriptorOrder() {
        write("raw/disc.cue", "FILE \"one.bin\" BINARY\nFILE \"two.bin\" BINARY\n")
        write("raw/one.bin", "one")
        write("raw/two.bin", "two")
        ZipOutputStream(File(root, "disc.zip").outputStream()).use { zip ->
            listOf("two.bin" to "two", "disc.cue" to "FILE \"one.bin\" BINARY\nFILE \"two.bin\" BINARY\n", "one.bin" to "one").forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        val scan = LibraryRepository(app).scan(uri, false, true, {}, {})
        assertEquals(2, scan.games.size)
        assertEquals(1, DuplicateDetector.groups(scan.games).size)
    }
    private fun sevenZip(name: String, vararg entries: Pair<String, String>) {
        File(root, name).parentFile?.mkdirs()
        org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(File(root, name)).use { out ->
            entries.forEach { (entry, text) ->
                out.putArchiveEntry(org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry().apply { this.name = entry })
                out.write(text.toByteArray()); out.closeArchiveEntry()
            }
        }
    }
    @Test fun testSevenZipDiscMatchesRawTracksAndIsCachedAndStopsOnRequest() {
        write("raw/disc.cue", "FILE \"one.bin\" BINARY\nFILE \"two.bin\" BINARY\n")
        write("raw/one.bin", "one")
        write("raw/two.bin", "two")
        sevenZip("disc.7z", "two.bin" to "two", "disc.cue" to "FILE \"one.bin\" BINARY\nFILE \"two.bin\" BINARY\n", "one.bin" to "one")
        val repository = LibraryRepository(app)
        val scan = repository.scan(uri, false, true, {}, {})
        assertEquals(2, scan.games.size)
        assertNull(scan.games.first { it.path == "disc.7z" }.warning)
        assertEquals(1, DuplicateDetector.groups(scan.games).size)
        // A second scan answers from the cache and agrees.
        assertEquals(scan.games.map { it.contents }, repository.scan(uri, false, false, {}, {}).games.map { it.contents })
        var calls = 0
        assertThrows(OperationStoppedException::class.java) {
            repository.scan(uri, false, true, { if (++calls > 8) throw OperationStoppedException("Stopped.") }, {})
        }
    }
    @Test fun testSevenZipRomIsIdentifiedAndKeepsItsExtensionWhenRenamed() {
        sevenZip("old/bad.7z", "inner.gb" to "hello")
        val hash = "hello".byteInputStream().use { RomFingerprint.read(it) }
        val catalogue = DatXml.read("""<datafile><header><name>Nintendo - Game Boy</name><version>x</version></header><game name="Game (USA)"><rom name="Game (USA).gb" size="5" sha1="${hash.sha1}"/></game></datafile>""".byteInputStream(), "fixture")
        val repository = LibraryRepository(app)
        val scan = repository.scan(uri, false, true, {}, {})
        val game = scan.games.single()
        assertNull(game.warning)
        val change = requireNotNull(ArchiveNaming.rename(DatMatcher(listOf(catalogue)).match(game), true, true))
        assertEquals(1, repository.applyRenames(uri, scan, listOf(change), {}))
        assertTrue(File(root, "gb/Game (USA).7z").exists())
        assertFalse(File(root, "old/bad.7z").exists())
    }
    @Test fun testBrokenSevenZipGetsAReadableWarning() {
        write("broken.7z", "not an archive")
        val warning = requireNotNull(LibraryRepository(app).scan(uri, false, true, {}, {}).games.single().warning)
        assertFalse(warning.startsWith("Unsupported format"))
    }
    @Test fun testNativeChdDeepScanRoundTrip() {
        val raw = File(root, "disc.iso")
        val bytes = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }
        raw.writeBytes(bytes)
        val binary = File(app.applicationInfo.nativeLibraryDir, "libchdman.so")
        val chd = File(root, "disc.chd")
        val process = ProcessBuilder(binary.path, "createdvd", "-i", raw.path, "-o", chd.path).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        assertEquals(log, 0, process.waitFor())
        val source = requireNotNull(DocumentFile.fromTreeUri(app, uri)?.findFile("disc.chd"))
        val contents = DeepDiscScanner(app).scan(source, "chd", uri, {}, {})
        assertEquals(bytes.inputStream().use { RomFingerprint.read(it) }, contents.single().hash)
        assertTrue(chd.exists())
    }
    /** Stopping used to kill the app: the killed converter's output pipe threw on a background thread. */
    @Test fun testStoppingDeepScanMidConversionDoesNotCrash() {
        val raw = File(root, "disc.iso")
        val random = java.util.Random(7)
        raw.outputStream().use { out -> val chunk = ByteArray(1024 * 1024); repeat(48) { random.nextBytes(chunk); out.write(chunk) } }
        val binary = File(app.applicationInfo.nativeLibraryDir, "libchdman.so")
        val chd = File(root, "disc.chd")
        val process = ProcessBuilder(binary.path, "createdvd", "-i", raw.path, "-o", chd.path).redirectErrorStream(true).start()
        assertEquals(process.inputStream.bufferedReader().readText(), 0, process.waitFor())
        raw.delete()
        val source = requireNotNull(DocumentFile.fromTreeUri(app, uri)?.findFile("disc.chd"))
        val workspaces = File(app.cacheDir, "deep-scan")
        var stopped = false
        try {
            DeepDiscScanner(app).scan(source, "chd", uri, {
                // Stop once the converter is running, which is when it has started writing its output.
                if (workspaces.walkTopDown().any { it.name == "disc.iso" }) { stopped = true; throw OperationStoppedException("Stopped.") }
            }, {})
        } catch (_: OperationStoppedException) {}
        Thread.sleep(1500) // Give the reader thread time to hit the broken pipe; a crash fails the whole run.
        assertTrue("Stop was never requested while the converter ran", stopped)
        assertTrue(workspaces.walkTopDown().none { it.isFile })
    }
    @Test fun testNativeRvzDeepScanRoundTrip() {
        val raw = File(root, "gc.iso")
        val bytes = ByteArray(2 * 1024 * 1024)
        "GTEST1".toByteArray().copyInto(bytes)
        byteArrayOf(0xc2.toByte(), 0x33, 0x9f.toByte(), 0x3d).copyInto(bytes, 0x1c)
        raw.writeBytes(bytes)
        val binary = File(app.applicationInfo.nativeLibraryDir, "libdolphintool.so")
        val rvz = File(root, "gc.rvz")
        val process = ProcessBuilder(binary.path, "convert", "-i", raw.path, "-o", rvz.path, "-f", "rvz", "-b", "131072", "-c", "zstd", "-l", "5").redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        assertEquals(log, 0, process.waitFor())
        val source = requireNotNull(DocumentFile.fromTreeUri(app, uri)?.findFile("gc.rvz"))
        val contents = DeepDiscScanner(app).scan(source, "rvz", uri, {}, {})
        assertEquals(bytes.inputStream().use { RomFingerprint.read(it) }, contents.single().hash)
        assertTrue(rvz.exists())
    }
    @Test fun testSyntheticXczRoundTripAndCancellation() {
        if (!com.chaquo.python.Python.isStarted()) com.chaquo.python.Python.start(com.chaquo.python.android.AndroidPlatform(app))
        val result = com.chaquo.python.Python.getInstance().getModule("mimir_nsz_fixture_tests").callAttr("run", File(app.cacheDir, "nsz-fixtures").path).toString()
        assertTrue(result.contains("passed"))
    }
    @Test fun testMissingTrackIsReportedRatherThanRenamed() {
        write("Broken.cue", "FILE \"missing.bin\" BINARY")
        val scan = LibraryRepository(app).scan(uri, false, true, {}, {})
        assertNotNull(scan.games.single().warning)
    }
}
