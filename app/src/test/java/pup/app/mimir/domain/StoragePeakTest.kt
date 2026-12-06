package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StoragePeakTest {
    private val gb = 1024L * 1024 * 1024

    @Test fun emptyQueueNeedsNothing() {
        assertEquals(StoragePeak.Need(0, 0), StoragePeak.of(emptyList()))
    }

    @Test fun singleOperationNeedsItsOwnWorstCase() {
        assertEquals(StoragePeak.Need(2 * gb, gb), StoragePeak.of(listOf(StorageStep(2 * gb, gb))))
    }

    @Test fun sourceReplacingBatchDoesNotAddUp() {
        // 100 conversions that each delete a 1 GB source and write at most 1.1 GB: growth is 0.1 GB each.
        val step = StorageStep(cacheBytes = 2 * gb, outputBytes = gb + gb / 10, freedBytes = gb)
        val need = StoragePeak.of(List(100) { step })
        assertEquals(2 * gb, need.cacheBytes)
        // The last operation needs its own 1.1 GB plus 99 earlier 0.1 GB increments.
        assertEquals(99 * (gb / 10) + gb + gb / 10, need.destinationBytes)
        // Summing every output would have asked for 110 GB.
        assertEquals(true, need.destinationBytes < 12 * gb)
    }

    @Test fun keepingSourcesAccumulatesOutputs() {
        val step = StorageStep(cacheBytes = gb, outputBytes = gb, freedBytes = 0)
        val need = StoragePeak.of(List(3) { step })
        assertEquals(3 * gb, need.destinationBytes)
        assertEquals(gb, need.cacheBytes)
    }

    @Test fun freedSpaceNeverGoesNegative() {
        // A big in-place shrink first must not make the later operation look free.
        val need = StoragePeak.of(listOf(StorageStep(0, gb, freedBytes = 5 * gb), StorageStep(0, 2 * gb)))
        assertEquals(2 * gb, need.destinationBytes)
    }

    @Test(expected = ArithmeticException::class) fun overflowFailsSafely() {
        StoragePeak.of(listOf(StorageStep(0, Long.MAX_VALUE), StorageStep(0, 1)))
    }
}
