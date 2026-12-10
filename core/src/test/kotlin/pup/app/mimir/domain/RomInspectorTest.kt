package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class RomInspectorTest {
    private fun blank(size: Int = RomInspector.HEADER_BYTES) = ByteArray(size)
    private fun ByteArray.put(at: Int, vararg v: Int) { v.forEachIndexed { i, x -> this[at + i] = x.toByte() } }
    private fun ByteArray.putText(at: Int, s: String) { s.forEachIndexed { i, c -> this[at + i] = c.code.toByte() } }
    private fun field(info: RomInfo, name: String) = info.fields.first { it.first == name }.second

    @Test fun gameBoyHeaderWithGoodChecksum() {
        val b = blank(32768)
        b.put(0x104, 0xCE, 0xED, 0x66, 0x66); b.putText(0x134, "TESTGAME"); b.put(0x148, 0); b.put(0x14A, 1)
        var sum = 0; for (i in 0x134..0x14C) sum = sum - (b[i].toInt() and 0xff) - 1
        b.put(0x14D, sum and 0xff)
        val info = RomInspector.inspect(b, 32768)!!
        assertEquals("Game Boy", info.system); assertEquals("TESTGAME", info.title)
        assertEquals("Correct", field(info, "Header checksum")); assertTrue(info.warnings.isEmpty())
    }

    @Test fun gameBoyWithWrongChecksumWarns() {
        val b = blank(32768); b.put(0x104, 0xCE, 0xED, 0x66, 0x66); b.putText(0x134, "BAD"); b.put(0x14D, 0x55)
        assertTrue(RomInspector.inspect(b, 32768)!!.warnings.any { "checksum" in it })
    }

    @Test fun gbaHeader() {
        val b = blank(0x200); b.put(0x04, 0x24, 0xFF, 0xAE, 0x51); b.put(0xB2, 0x96); b.putText(0xA0, "ADVENTURE"); b.putText(0xAC, "ABCE")
        var sum = 0; for (i in 0xA0..0xBC) sum += b[i].toInt() and 0xff
        b.put(0xBD, (-(sum + 0x19)) and 0xff)
        val info = RomInspector.inspect(b, 0x200)!!
        assertEquals("Game Boy Advance", info.system); assertEquals("USA", field(info, "Region")); assertEquals("Correct", field(info, "Header checksum"))
    }

    @Test fun nesHeader() {
        val b = blank(64); b.put(0, 0x4E, 0x45, 0x53, 0x1A, 2, 1, 0x11, 0x00)
        val info = RomInspector.inspect(b, 16 + 32 * 1024 + 8 * 1024L)!!
        assertEquals("NES", info.system); assertEquals("1", field(info, "Mapper")); assertEquals("Vertical", field(info, "Mirroring"))
        assertTrue(info.warnings.isEmpty())
        assertTrue(RomInspector.inspect(b, 1000)!!.warnings.isNotEmpty())
    }

    @Test fun n64ByteSwappedIsRecognisedAndTitleRead() {
        val z64 = blank(0x100); z64.put(0, 0x80, 0x37, 0x12, 0x40); z64.putText(0x20, "MARIO TEST"); z64.putText(0x3B, "NXXE")
        val v64 = z64.copyOf(); for (i in 0 until 0x40 step 2) { val t = v64[i]; v64[i] = v64[i + 1]; v64[i + 1] = t }
        val info = RomInspector.inspect(v64, 0x100)!!
        assertEquals("MARIO TEST", info.title); assertEquals("USA", field(info, "Region")); assertTrue(field(info, "Byte order").startsWith("Byte"))
    }

    @Test fun megaDriveHeader() {
        val b = blank(0x200); b.putText(0x100, "SEGA MEGA DRIVE "); b.putText(0x150, "SONIC TEST"); b.putText(0x1F0, "JUE")
        val info = RomInspector.inspect(b, 0x200)!!
        assertEquals("Mega Drive / Genesis", info.system); assertEquals("SONIC TEST", info.title); assertEquals("JUE", field(info, "Regions"))
    }

    @Test fun snesLoRomWithAndWithoutCopierHeader() {
        fun rom(copier: Int): ByteArray {
            val b = blank(); val h = 0x7FC0 + copier
            b.putText(h, "SNES TEST"); b.put(h + 0x19, 1); b.put(h + 0x17, 8)
            b.put(h + 0x1C, 0xFF, 0xFF, 0x00, 0x00)   // complement 0xFFFF, checksum 0x0000
            return b
        }
        assertEquals("USA", field(RomInspector.inspect(rom(0), 512 * 1024)!!, "Region"))
        assertEquals("Yes (512 bytes, not part of the game)", field(RomInspector.inspect(rom(512), 512 * 1024 + 512)!!, "Copier header"))
    }

    @Test fun unknownDataIsNotARom() {
        assertNull(RomInspector.inspect(blank(), 100000))
    }
}
