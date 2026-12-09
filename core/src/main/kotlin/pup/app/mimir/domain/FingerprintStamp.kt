package pup.app.mimir.domain

/** Providers without reliable modification metadata must be read again. */
data class FingerprintStamp(val identity: String, val size: Long, val modified: Long, val version: Int) {
    fun reusableFor(current: FingerprintStamp): Boolean = size > 0 && modified > 0 && this == current
}
