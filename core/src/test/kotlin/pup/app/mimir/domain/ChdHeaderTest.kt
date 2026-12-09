package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChdHeaderTest {
    private fun header(version: Int, tag: String = "MComprHD"): ByteArray {
        val bytes = ByteArray(124)
        tag.toByteArray(Charsets.US_ASCII).copyInto(bytes)
        bytes[12] = (version ushr 24).toByte(); bytes[13] = (version ushr 16).toByte()
        bytes[14] = (version ushr 8).toByte(); bytes[15] = version.toByte()
        return bytes
    }
    private fun versionOf(bytes: ByteArray) = ChdHeader.version(ImageReader { position, buffer, offset, length ->
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + length)
    }, bytes.size.toLong())

    @Test fun readsTheVersionOfEachFormat() {
        for (v in 1..5) assertEquals(v, versionOf(header(v)))
    }
    @Test fun rejectsFilesThatAreNotChds() {
        assertNull(versionOf(header(5, tag = "NotAChd!!")))
        assertNull(versionOf(ByteArray(8)))
    }
    @Test fun rejectsVersionsThatDoNotExist() {
        assertNull(versionOf(header(0))); assertNull(versionOf(header(9)))
    }
    @Test fun recognisesWhatKindOfDiscAChdHolds() {
        assertEquals(ChdContent.CdRom, ChdContent.fromInfo("Metadata:      Tag='CHT2'  Index=0  Length=54 bytes"))
        assertEquals(ChdContent.Dvd, ChdContent.fromInfo("Metadata:      Tag='DVD '  Index=0  Length=1 bytes"))
        assertNull(ChdContent.fromInfo("Metadata:      Tag='CHGD'  Index=0"))
        assertNull(ChdContent.fromInfo("no metadata"))
    }
}
