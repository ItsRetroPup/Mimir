package pup.app.mimir.domain

/**
 * What one queued operation needs while it runs, and what it leaves behind once it finishes.
 *
 * @param cacheBytes temporary space in internal storage, released when the operation ends.
 * @param outputBytes worst-case size of the file written to the library while the source still exists.
 * @param freedBytes space given back once the operation succeeds (a source that is deleted or replaced).
 */
internal data class StorageStep(val cacheBytes: Long, val outputBytes: Long, val freedBytes: Long = 0L)

/**
 * Operations run one after another, so a queue never needs the sum of every operation's worst case.
 * It needs the largest amount that is in use at any single moment: the space earlier operations have
 * permanently added, plus what the current one needs while it works.
 */
internal object StoragePeak {
    data class Need(val cacheBytes: Long, val destinationBytes: Long)

    fun of(steps: List<StorageStep>): Need {
        var peakCache = 0L
        var peakDestination = 0L
        // Net growth of the library so far. Never allowed below zero: space freed by a deletion is
        // credited against growth, but not counted as extra room for later operations.
        var committed = 0L
        steps.forEach { step ->
            peakCache = maxOf(peakCache, step.cacheBytes)
            peakDestination = maxOf(peakDestination, Math.addExact(committed, step.outputBytes))
            committed = maxOf(0L, Math.addExact(committed, step.outputBytes) - step.freedBytes)
        }
        return Need(peakCache, peakDestination)
    }
}
