package pup.app.mimir.domain

import org.junit.Assert.*
import org.junit.Test

class StorageBudgetTest {
    @Test fun sharedVolumeAccountsForSimultaneousCacheAndDestination() {
        val (shared, unused) = StorageBudget(100_000_000, 200_000_000).required(true)
        assertTrue(shared > 300_000_000)
        assertEquals(0L, unused)
        val separate = StorageBudget(100_000_000, 200_000_000).required(false)
        assertTrue(separate.first > 100_000_000)
        assertTrue(separate.second > 200_000_000)
    }
    @Test fun streamingNeedsNoCacheReserve() { assertEquals(0L, StorageBudget(0, 42).required(false).first) }
    @Test(expected = ArithmeticException::class) fun failsSafelyOnOverflow() { StorageBudget(Long.MAX_VALUE, 1).required(true) }
}
