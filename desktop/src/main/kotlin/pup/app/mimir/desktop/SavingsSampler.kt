package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Works out a savings estimate by really converting a few of the games in a preview.
 * The test conversions go into a scratch folder inside Mimir's own storage and are deleted straight away.
 * The originals are never changed, and nothing is written next to them.
 */
internal object SavingsSampler {
    /** Games bigger than this are not used as samples, so an estimate never takes hours. */
    const val MAX_SAMPLE_BYTES = 2L * 1024 * 1024 * 1024

    /** Up to [count] games spread across the size range (not just the smallest), so the sample is representative. */
    fun pick(items: List<WorkItem>, count: Int = 3, maxBytes: Long = MAX_SAMPLE_BYTES): List<WorkItem> {
        val candidates = items.filter { it.inputBytes in 1..maxBytes }.sortedBy { it.inputBytes }
        if (candidates.size <= count) return candidates
        // Take the games a sixth, half and five sixths of the way up the size order (for count = 3).
        return (0 until count).map { i -> candidates[((2 * i + 1) * candidates.size) / (2 * count)] }.distinctBy { it.id }
    }

    /**
     * Converts each sample into [scratchRoot] and records input and output sizes. A sample that fails is skipped
     * (its message is returned) rather than failing the whole estimate. Stops quickly when [token] is cancelled.
     */
    fun run(samples: List<WorkItem>, executor: JobExecutor, scratchRoot: Path, token: StopToken, progress: (Int, Int) -> Unit = { _, _ -> }): Pair<List<SamplePoint>, List<String>> {
        val points = mutableListOf<SamplePoint>(); val problems = mutableListOf<String>()
        Files.createDirectories(scratchRoot)
        samples.forEachIndexed { index, item ->
            token.check(); progress(index, samples.size)
            val dir = Files.createTempDirectory(scratchRoot, "sample-")
            try {
                // Same job, but written into the scratch folder: nothing to overwrite, nothing deleted afterwards.
                val trial = item.copy(id = UUID.randomUUID().toString(), target = dir.resolve(Path.of(item.target).fileName).toString(),
                    targetStamp = null, overwrite = false, deleteSource = false)
                val output = executor.execute(trial, token) { _, _ -> }
                points += SamplePoint(item.inputBytes, output)
            } catch (e: WorkStopped) { throw e } catch (e: Exception) { problems += "${item.title}: ${e.message}" }
            finally { deleteTree(dir) }
        }
        progress(samples.size, samples.size)
        return points to problems
    }

    private fun deleteTree(dir: Path) {
        if (Files.exists(dir)) Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { runCatching { Files.deleteIfExists(it) } } }
    }
}
