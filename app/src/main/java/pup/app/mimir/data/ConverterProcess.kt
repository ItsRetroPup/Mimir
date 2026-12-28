package pup.app.mimir.data

import java.io.File
import kotlin.concurrent.thread

/**
 * Runs one bundled command-line tool and returns what it printed. Fails when the tool reports an error,
 * and kills it when the user presses Stop.
 */
internal fun runConverterProcess(
    command: List<String>,
    directory: File,
    failureMessage: String,
    cancellation: OperationCancellation? = null,
    onProgress: ((Float) -> Unit)? = null,
    maxLogLength: Int = 4_000,
): String {
    val process = ProcessBuilder(command).directory(directory).redirectErrorStream(true).start()
    onProgress?.invoke(0f)
    var log = ""
    val logReader = thread(start = true, isDaemon = true) {
        // An exception thrown on a plain thread like this one closes the whole app, so a read
        // error (Stop closes the stream while it is being read) only ends the log here.
        log = runCatching { readConverterOutput(process.inputStream, onProgress, maxLogLength) }.getOrDefault("")
    }
    while (process.isAlive) {
        if (cancellation?.shouldInterruptCurrentOperation() == true) {
            process.destroyForcibly()
            logReader.join()
            throw OperationStoppedException("Conversion stopped by user.")
        }
        Thread.sleep(PROCESS_POLL_INTERVAL_MS)
    }
    logReader.join()
    require(process.waitFor() == 0) { failureMessage + if (log.isBlank()) "" else "\n$log" }
    onProgress?.invoke(1f)
    return log
}

private const val PROCESS_POLL_INTERVAL_MS = 100L
