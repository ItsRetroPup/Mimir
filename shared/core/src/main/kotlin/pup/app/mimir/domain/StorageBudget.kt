package pup.app.mimir.domain

/** Additional bytes required while existing sources remain intact. */
data class StorageBudget(val cacheBytes: Long, val destinationBytes: Long) {
    init { require(cacheBytes >= 0 && destinationBytes >= 0) }
    fun required(sameVolume: Boolean): Pair<Long, Long> {
        fun reserve(bytes: Long): Long = if (bytes == 0L) 0L else Math.addExact(bytes, maxOf(64L * 1024 * 1024, bytes / 20))
        return if (sameVolume) reserve(Math.addExact(cacheBytes, destinationBytes)) to 0L
        else reserve(cacheBytes) to reserve(destinationBytes)
    }
    companion object {
        fun outputBound(inputBytes: Long): Long = Math.addExact(inputBytes, maxOf(inputBytes / 10, 1024L * 1024))
    }
}
