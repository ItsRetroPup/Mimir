package pup.app.mimir.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class HashReportTest {
    @get:Rule val temp = TemporaryFolder()
    private fun dir(): Path = temp.newFolder().toPath()

    @Test fun hashesMatchTheKnownValuesForAbc() {
        val file = Files.writeString(dir().resolve("abc.txt"), "abc")
        val h = FileHashes.compute(file, StopToken())
        assertEquals(3, h.size)
        assertEquals("352441c2", h.crc32)
        assertEquals("900150983cd24fb0d6963f7d28e17f72", h.md5)
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", h.sha1)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", h.sha256)
    }

    @Test fun scanUsesRelativePathsSkipsWorkFoldersAndReusesTheCache() {
        val root = dir(); Files.createDirectories(root.resolve("PS1")); Files.createDirectories(root.resolve(".mimir-work"))
        Files.writeString(root.resolve("PS1/a.bin"), "abc"); Files.writeString(root.resolve("b.iso"), "hello"); Files.writeString(root.resolve(".mimir-work/tmp"), "x")
        val cacheFile = dir().resolve("cache.json")
        val cache = HashCache(cacheFile)
        var cached = 0
        val first = HashReport.scan(root, cache, StopToken(), Instant.EPOCH) { cached = it.fromCache }
        assertEquals(listOf("b.iso", "PS1/a.bin"), first.files.map { it.path }); assertEquals(0, cached)
        // A second scan, from a cache reloaded from disk, hashes nothing new.
        val second = HashReport.scan(root, HashCache(cacheFile), StopToken(), Instant.EPOCH) { cached = it.fromCache }
        assertEquals(first.files, second.files); assertEquals(2, cached)
    }

    @Test fun aChangedFileIsHashedAgain() {
        val root = dir(); val file = Files.writeString(root.resolve("a.bin"), "abc")
        val cache = HashCache(null)
        val before = HashReport.scan(root, cache, StopToken()).files.single()
        Files.writeString(file, "abcd")   // different size, so the old entry no longer applies
        val after = HashReport.scan(root, cache, StopToken()).files.single()
        assertEquals(4, after.size); assertFalse(before.sha256 == after.sha256)
    }

    @Test fun aDamagedCacheFileIsIgnoredAndClearingRemovesIt() {
        val file = Files.writeString(dir().resolve("cache.json"), "{ this is not json")
        val cache = HashCache(file)
        assertEquals(0, cache.size)
        cache.put(Path.of("/x"), 1, 1, FileHashes(1, "0", "0", "0", "0")); cache.save()
        assertNotNull(HashCache(file).get(Path.of("/x"), 1, 1)); assertNull(HashCache(file).get(Path.of("/x"), 2, 1))
        cache.clear(); assertTrue(!Files.exists(file))
    }

    @Test fun reportsWriteAllThreeFormatsSafely() {
        val report = HashReport("2026-12-09T00:00:00Z", "Roms", listOf(HashRow("<b>=x,\".iso", 5, "00000000", "m", "s1", "s2")))
        assertEquals(1, Json.parseToJsonElement(report.toJson()).jsonObject["files"]!!.jsonArray.size)
        assertTrue(report.toCsv().lines()[1].startsWith("\"<b>=x,\"\".iso\","))   // starts with "<", so only quoting, no apostrophe
        assertFalse(report.toHtml().contains("<b>=x"))
    }
}
