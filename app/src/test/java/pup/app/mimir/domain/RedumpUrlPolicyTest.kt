package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class RedumpUrlPolicyTest {
    private val start = URL("https://redump.info/datfile/gc/")

    @Test fun allowsOnlyHttpsRedumpHosts() {
        assertTrue(RedumpUrlPolicy.isAllowed(start))
        assertTrue(RedumpUrlPolicy.isAllowed(URL("https://www.redump.info/datfile/gc/")))
        assertFalse(RedumpUrlPolicy.isAllowed(URL("http://redump.info/datfile/gc/")))
        assertFalse(RedumpUrlPolicy.isAllowed(URL("https://evil.example/datfile/gc/")))
        assertFalse(RedumpUrlPolicy.isAllowed(URL("https://redump.info.evil.example/")))
        assertFalse(RedumpUrlPolicy.isAllowed(URL("https://redump.info@evil.example/")))
        assertFalse(RedumpUrlPolicy.isAllowed(URL("https://user:pw@redump.info/")))
        assertFalse(RedumpUrlPolicy.isAllowed(URL("https://redump.info:8443/")))
    }

    @Test fun followsRelativeAndAbsoluteRedirectsWithinRedump() {
        assertEquals(URL("https://redump.info/datfile/gc/new"), RedumpUrlPolicy.redirectTarget(start, "/datfile/gc/new"))
        assertEquals(URL("https://www.redump.info/x"), RedumpUrlPolicy.redirectTarget(start, "https://www.redump.info/x"))
    }

    @Test fun rejectsRedirectsOffRedumpOrDowngradedOrMalformed() {
        assertNull(RedumpUrlPolicy.redirectTarget(start, "https://evil.example/dat.zip"))
        assertNull(RedumpUrlPolicy.redirectTarget(start, "http://redump.info/dat.zip"))
        assertNull(RedumpUrlPolicy.redirectTarget(start, "//evil.example/dat.zip"))
        assertNull(RedumpUrlPolicy.redirectTarget(start, "ftp://redump.info/dat.zip"))
        assertNull(RedumpUrlPolicy.redirectTarget(start, null))
        assertNull(RedumpUrlPolicy.redirectTarget(start, "  "))
    }
}
