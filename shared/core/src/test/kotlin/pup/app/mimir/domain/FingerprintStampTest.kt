package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test
class FingerprintStampTest {
    private val stamp = FingerprintStamp("document:1", 123, 42, 1)
    @Test fun invalidatesChangedIdentitySizeTimeAndScannerVersion() {
        assertTrue(stamp.reusableFor(stamp.copy()))
        listOf(stamp.copy(identity = "document:2"), stamp.copy(size = 124), stamp.copy(modified = 43), stamp.copy(version = 2)).forEach { assertFalse(stamp.reusableFor(it)) }
    }
    @Test fun neverReusesUnknownProviderMetadata() {
        assertFalse(stamp.copy(modified = 0).let { it.reusableFor(it) })
        assertFalse(stamp.copy(size = 0).let { it.reusableFor(it) })
    }
}
