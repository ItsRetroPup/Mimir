package pup.app.mimir.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/** Stopping a scan kills its child process, which breaks the pipe being read on a background thread. */
class ConverterOutputTest {
    private fun brokenAfter(text: String, error: IOException = InterruptedIOException("read interrupted")) = object : InputStream() {
        private val source = ByteArrayInputStream(text.toByteArray())
        override fun read(): Int = source.read().takeIf { it >= 0 } ?: throw error
    }

    @Test fun collectLinesKeepsWhatWasReadWhenThePipeBreaks() {
        val lines = mutableListOf<String>()
        collectLines(brokenAfter("one\ntwo\npartial")) { lines += it }
        assertEquals(listOf("one", "two"), lines.take(2))
    }

    @Test fun collectLinesReadsEverythingFromAHealthyPipe() {
        val lines = mutableListOf<String>()
        collectLines(ByteArrayInputStream("a\nb\n".toByteArray())) { lines += it }
        assertEquals(listOf("a", "b"), lines)
    }

    @Test fun readConverterOutputSurvivesABrokenPipe() {
        val progress = mutableListOf<Float>()
        val log = readConverterOutput(brokenAfter("Compressing, 50.0% complete...\r"), { progress += it })
        assertEquals(listOf(0.5f), progress)
        assertEquals(true, log.contains("50.0%"))
    }
}
