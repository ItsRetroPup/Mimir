package pup.app.mimir.data

import java.io.InputStream
import java.io.OutputStream

/**
 * One conversion has four steps: copy the source into the app cache, run the converter, check the
 * result, and write it back to the ROM folder. Each step gets its own slice of the progress bar,
 * so the bar keeps moving while a large disc image is copied off a slow SD card.
 */
object ConversionPhases {
    /** Copying the source into the cache fills 0% to 10%. */
    const val STAGED = 0.1f

    /** The converter fills 10% to 75%. */
    const val CONVERTED = 0.75f

    /** Checking the new file fills 75% to 90%; writing the output back fills the rest. */
    const val VERIFIED = 0.9f
}

/** Maps a step's own 0..1 progress onto its slice of the whole bar, from [start] to [end]. */
fun ((Float) -> Unit).slice(start: Float, end: Float): (Float) -> Unit =
    { progress -> this(start + (end - start) * progress.coerceIn(0f, 1f)) }

/**
 * Counts bytes copied out of [totalBytes] and reports them as 0..1. It reports only once the
 * value has moved by half a percent, so a 4 GB copy doesn't flood the screen with updates.
 */
class ByteProgress(
    private val totalBytes: Long,
    private val onProgress: ((Float) -> Unit)?,
) {
    private var copiedBytes = 0L
    private var reported = 0f

    fun add(bytes: Long) {
        if (onProgress == null || totalBytes <= 0L) return
        copiedBytes += bytes
        val progress = (copiedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
        if (progress - reported >= REPORT_STEP || (progress == 1f && reported < 1f)) {
            reported = progress
            onProgress.invoke(progress)
        }
    }

    private companion object {
        const val REPORT_STEP = 0.005f
    }
}

/**
 * Copies [input] to [output] in 1 MiB chunks, reporting each chunk to [progress]. Big chunks
 * mean fewer trips through Android's storage layer than the default 8 KiB copy. [shouldStop]
 * is checked between chunks, so Stop works during a long copy.
 */
fun copyWithProgress(
    input: InputStream,
    output: OutputStream,
    progress: ByteProgress,
    shouldStop: (() -> Boolean)? = null,
) {
    val buffer = ByteArray(COPY_BUFFER_BYTES)
    while (true) {
        if (shouldStop?.invoke() == true) throw OperationStoppedException("Conversion stopped by user.")
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
        progress.add(read.toLong())
    }
}

private const val COPY_BUFFER_BYTES = 1 shl 20
