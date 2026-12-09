package pup.app.mimir.desktop

import pup.app.mimir.domain.*

import org.junit.Assert.*
import org.junit.Test

class CpuLimitTest {
    @Test fun defaultLimitChangesNothing() {
        val limit = CpuLimit()
        assertTrue(limit.chdmanArgs(8).isEmpty())
        assertEquals(listOf("chdman", "x"), limit.wrap(listOf("chdman", "x"), windows = false))
    }
    @Test fun threadCapBecomesChdmanFlagAndNeverExceedsCores() {
        assertEquals(listOf("-np", "4"), CpuLimit(threads = 4).chdmanArgs(8))
        assertEquals(listOf("-np", "2"), CpuLimit(threads = 16).chdmanArgs(2))
    }
    @Test fun lowPriorityUsesNiceExceptOnWindows() {
        val limit = CpuLimit(lowPriority = true)
        assertEquals(listOf("nice", "-n", "10", "chdman"), limit.wrap(listOf("chdman"), windows = false))
        assertEquals(listOf("chdman"), limit.wrap(listOf("chdman"), windows = true))
    }
    @Test fun menuChoicesStartWithAllAndStayBelowCoreCount() {
        assertEquals(listOf(0, 4, 2, 1), CpuLimit.choices(8))
        assertEquals(listOf(0), CpuLimit.choices(1))
        assertEquals("4 of 8 cores", CpuLimit.label(4, 8)); assertEquals("All cores (8)", CpuLimit.label(0, 8))
    }
}
