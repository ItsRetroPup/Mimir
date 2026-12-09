package pup.app.mimir.domain

/** One sample game that was really converted: how big it was and how big the result came out. */
data class SamplePoint(val inputBytes: Long, val outputBytes: Long)

/**
 * A guess at how much space a whole batch will save, scaled up from a few games that were really converted.
 * It is only an estimate: games compress differently, so [bestSavedBytes] and [worstSavedBytes] show the spread
 * seen in the samples, and the real result can fall outside it.
 */
data class SavingsEstimate(
    val sampleCount: Int,
    val totalInputBytes: Long,
    /** Based on the middle (median) sample. */
    val likelySavedBytes: Long,
    val bestSavedBytes: Long,
    val worstSavedBytes: Long,
    /** Output size as a share of input size for the middle sample, so 0.4 means "40% of the original". */
    val likelyRatio: Double,
) {
    companion object {
        /** Null when there is nothing to base an estimate on. */
        fun from(samples: List<SamplePoint>, totalInputBytes: Long): SavingsEstimate? {
            val usable = samples.filter { it.inputBytes > 0 && it.outputBytes >= 0 }
            if (usable.isEmpty() || totalInputBytes <= 0) return null
            val ratios = usable.map { it.outputBytes.toDouble() / it.inputBytes }.sorted()
            val median = if (ratios.size % 2 == 1) ratios[ratios.size / 2] else (ratios[ratios.size / 2 - 1] + ratios[ratios.size / 2]) / 2
            fun saved(ratio: Double) = Math.round(totalInputBytes * (1.0 - ratio))
            return SavingsEstimate(usable.size, totalInputBytes, saved(median), saved(ratios.first()), saved(ratios.last()), median)
        }
    }

    /** One plain sentence for the screen. Negative savings (files that would grow) are said as such. */
    fun describe(): String {
        fun amount(bytes: Long) = if (bytes >= 0) RunReport.formatBytes(bytes) else "-${RunReport.formatBytes(-bytes)}"
        val range = if (bestSavedBytes == worstSavedBytes) "" else ", somewhere between ${amount(worstSavedBytes)} and ${amount(bestSavedBytes)}"
        return "Estimate: about ${amount(likelySavedBytes)} saved$range, based on converting $sampleCount sample ${if (sampleCount == 1) "game" else "games"}. Real results will differ."
    }
}
