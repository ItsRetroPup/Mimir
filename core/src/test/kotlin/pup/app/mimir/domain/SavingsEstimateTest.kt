package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavingsEstimateTest {
    @Test fun usesTheMiddleSampleAndShowsTheSpread() {
        // Ratios 0.2, 0.5 and 0.9 across 1000 bytes of samples; 10,000 bytes to convert in total.
        val e = SavingsEstimate.from(listOf(SamplePoint(100, 20), SamplePoint(100, 90), SamplePoint(100, 50)), 10_000)!!
        assertEquals(3, e.sampleCount); assertEquals(0.5, e.likelyRatio, 1e-9)
        assertEquals(5_000, e.likelySavedBytes); assertEquals(8_000, e.bestSavedBytes); assertEquals(1_000, e.worstSavedBytes)
    }

    @Test fun anEvenNumberOfSamplesAveragesTheTwoMiddleOnes() {
        val e = SavingsEstimate.from(listOf(SamplePoint(100, 40), SamplePoint(100, 60)), 1_000)!!
        assertEquals(0.5, e.likelyRatio, 1e-9); assertEquals(500, e.likelySavedBytes)
    }

    @Test fun nothingToGoOnMeansNoEstimate() {
        assertNull(SavingsEstimate.from(emptyList(), 1000)); assertNull(SavingsEstimate.from(listOf(SamplePoint(0, 0)), 1000)); assertNull(SavingsEstimate.from(listOf(SamplePoint(10, 5)), 0))
    }

    @Test fun theSentenceSaysItIsAnEstimateAndHandlesGrowth() {
        val text = SavingsEstimate.from(listOf(SamplePoint(100, 120)), 2048)!!.describe()
        assertTrue(text, text.startsWith("Estimate: about -")); assertTrue(text.contains("1 sample game")); assertTrue(text.contains("Real results will differ"))
    }
}
