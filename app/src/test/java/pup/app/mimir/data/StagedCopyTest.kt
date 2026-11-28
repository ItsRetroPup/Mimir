package pup.app.mimir.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class StagedCopyTest {
    @Test
    fun copiesEveryByteAndEndsAtFullProgress() {
        val data = ByteArray(3 * 1024 * 1024 + 17) { (it % 251).toByte() }
        val reported = mutableListOf<Float>()
        val output = ByteArrayOutputStream()

        copyWithProgress(data.inputStream(), output, ByteProgress(data.size.toLong(), reported::add))

        assertArrayEquals(data, output.toByteArray())
        assertEquals(1f, reported.last(), 0f)
        assertTrue(reported.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun skipsTinyStepsSoTheScreenIsNotFlooded() {
        val reported = mutableListOf<Float>()
        val progress = ByteProgress(totalBytes = 10_000, onProgress = reported::add)

        repeat(10_000) { progress.add(1) }

        // At most one report per half percent, plus the final 100%.
        assertTrue(reported.size <= 201)
        assertEquals(1f, reported.last(), 0f)
    }

    @Test(expected = OperationStoppedException::class)
    fun stopsBetweenChunks() {
        copyWithProgress(ByteArray(10).inputStream(), ByteArrayOutputStream(), ByteProgress(10, null)) { true }
    }

    @Test
    fun sliceMapsAStepOntoItsPartOfTheBar() {
        val reported = mutableListOf<Float>()
        val wholeBar: (Float) -> Unit = { reported.add(it) }
        val converter = wholeBar.slice(ConversionPhases.STAGED, ConversionPhases.CONVERTED)

        converter(0f)
        converter(0.5f)
        converter(1f)

        assertEquals(listOf(0.1f, 0.5f, 0.9f), reported.map { Math.round(it * 100) / 100f })
    }
}
