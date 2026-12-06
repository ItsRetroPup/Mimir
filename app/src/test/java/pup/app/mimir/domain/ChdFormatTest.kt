package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer

class ChdFormatTest {
    /** A minimal CHD v5 file: header, then one metadata entry per tag chained in order. */
    private fun chd(vararg tags: String, logical: Long = 700L * 1024 * 1024, loop: Boolean = false, version: Int = 5): ByteArray {
        val entries = tags.size
        val first = 124L
        val out = ByteBuffer.allocate(124 + 16 * entries + 64)
        out.put("MComprHD".toByteArray()); out.putInt(124); out.putInt(version)
        out.position(32); out.putLong(logical)
        out.position(48); out.putLong(if (entries == 0) 0L else first)
        tags.forEachIndexed { index, tag ->
            val at = 124 + 16 * index
            out.position(at); out.put(tag.toByteArray()); out.putInt(0)
            val next = when { index < entries - 1 -> (at + 16).toLong(); loop -> first; else -> 0L }
            out.putLong(next)
        }
        return out.array()
    }

    private fun inspect(bytes: ByteArray) = ChdFormat.inspect({ position, buffer, offset, length ->
        System.arraycopy(bytes, position.toInt(), buffer, offset, length)
    }, bytes.size.toLong())

    @Test fun recognisesCdTrackMetadata() {
        assertEquals(ChdKind.Cd, inspect(chd("CHT2", "CHT2")).kind)
        assertEquals(ChdKind.Cd, inspect(chd("CHTR")).kind)
        assertEquals(ChdKind.Cd, inspect(chd("CHGD")).kind)
    }

    @Test fun recognisesDvdMetadata() {
        assertEquals(ChdKind.Dvd, inspect(chd("DVD ")).kind)
    }

    @Test fun cdWinsWhenBothAppear() {
        assertEquals(ChdKind.Cd, inspect(chd("DVD ", "CHT2")).kind)
    }

    @Test fun otherImagesAreNotDiscs() {
        assertEquals(ChdKind.Other, inspect(chd("GDDD")).kind)
        assertEquals(ChdKind.Other, inspect(chd()).kind)
    }

    @Test fun readsLogicalSize() {
        assertEquals(12345L, inspect(chd("DVD ", logical = 12345)).logicalBytes)
    }

    @Test fun rejectsOtherVersionsAndBrokenFiles() {
        assertThrows(IllegalArgumentException::class.java) { inspect(chd("CHT2", version = 4)) }
        assertThrows(IllegalArgumentException::class.java) { inspect(ByteArray(10)) }
        assertThrows(IllegalArgumentException::class.java) { inspect(chd("CHT2", logical = 0)) }
    }

    @Test fun metadataLoopsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { inspect(chd("CHT2", "CHT2", loop = true)) }
    }
}
