package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class DatLibraryTest {
    private val hash = "hello".byteInputStream().use { RomFingerprint.read(it) }
    private fun xml(body: String) = """<?xml version="1.0"?><!DOCTYPE datafile SYSTEM "http://invalid.test/dat.dtd"><datafile><header><name>Nintendo - Game Boy</name><version>20261205</version></header>$body</datafile>"""
    @Test fun importsStandardDatAndMatchesContentRatherThanName() {
        val dat = DatXml.read(xml("""<game name="Hello (USA)"><rom name="Hello (USA).gb" size="5" sha1="${hash.sha1}"/></game>""").byteInputStream(), "fixture")
        val game = LibraryGame("bad.gb", listOf("bad.gb"), listOf(LibraryContent("bad.gb", hash)))
        val match = DatMatcher(listOf(dat)).match(game)
        assertEquals("Hello (USA)", match.matched?.name)
        assertEquals(mapOf("bad.gb" to "gb/Hello (USA).gb"), LibraryNaming.rename(match, true, true)?.moves)
    }
    @Test fun wholeDiscRequiresEveryTrack() {
        val rom = DatRom("Track.bin", 5, "", "", hash.sha1)
        val dat = DatCatalogue("PS1", "", "fixture", listOf(DatGame("Two tracks", listOf(rom, rom.copy(name = "Track2.bin")))))
        val game = LibraryGame("disc.cue", listOf("disc.cue", "Track.bin"), listOf(LibraryContent("Track.bin", hash)))
        assertNull(DatMatcher(listOf(dat)).match(game).matched)
    }
    @Test fun ambiguousMatchesStayUnchanged() {
        val rom = DatRom("Game.gb", 5, "", "", hash.sha1)
        val dat = DatCatalogue("GB", "", "", listOf(DatGame("A", listOf(rom)), DatGame("B", listOf(rom))))
        val game = LibraryGame("bad.gb", listOf("bad.gb"), listOf(LibraryContent("bad.gb", hash)))
        assertEquals("Ambiguous DAT match", DatMatcher(listOf(dat)).match(game).reason)
    }
    @Test fun movingDiscUpdatesRelativePlaylistAndTrackReferences() {
        val moves = mapOf("old/disc.cue" to "psx/Game.cue", "old/track.bin" to "psx/Game.bin")
        assertEquals("FILE \"Game.bin\" BINARY", LibraryNaming.rewriteReferences("old/disc.cue", "FILE \"track.bin\" BINARY", moves))
        assertEquals("../psx/Game.cue", LibraryNaming.rewriteReferences("old/Game.m3u", "disc.cue", moves))
        assertEquals("../psx/Game.cue", LibraryNaming.rewriteReferences("lists/Game.m3u", "../old/disc.cue", moves))
    }
    @Test fun preservesCrLfAndUpdatesUnquotedCueReferences() {
        val moves = mapOf("a.cue" to "Game.cue", "track.bin" to "New Track.bin")
        assertEquals("FILE \"New Track.bin\" BINARY\r\n", LibraryNaming.rewriteReferences("a.cue", "FILE track.bin BINARY\r\n", moves))
        assertEquals("FILE \"same.bin\" BINARY\r\n", LibraryNaming.rewriteReferences("other.cue", "FILE \"same.bin\" BINARY\r\n", moves))
    }
    @Test fun fingerprintsUseUncompressedBytes() {
        assertEquals("aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d", hash.sha1)
        assertEquals("3610a686", hash.crc)
    }
    @Test(expected = Exception::class) fun rejectsEntityExpansion() {
        DatXml.read("""<!DOCTYPE datafile [<!ENTITY x "boom">]><datafile><header><name>&x;</name></header></datafile>""".byteInputStream(), "unsafe")
    }
    @Test(expected = IllegalArgumentException::class) fun neverUsesTraversalFromDatNames() { LibraryNaming.safeName("..") }
}
