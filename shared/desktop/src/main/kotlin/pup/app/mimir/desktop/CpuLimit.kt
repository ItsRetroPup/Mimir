package pup.app.mimir.desktop

/**
 * How hard a converter may work the computer: how many threads it may use, and whether it
 * should yield to your other apps. Lets people run a big job in the background.
 */
data class CpuLimit(val threads: Int = 0, val lowPriority: Boolean = false) {
    /** Thread count to pass on, or null for "let the tool decide" (all cores). */
    fun effectiveThreads(cores: Int = cpuCores()): Int? = if (threads <= 0) null else threads.coerceIn(1, cores)

    /** Extra chdman arguments for compression: `-np N` caps its worker threads. */
    fun chdmanArgs(cores: Int = cpuCores()): List<String> = effectiveThreads(cores)?.let { listOf("-np", it.toString()) }.orEmpty()

    /**
     * Run the command at lower priority by putting `nice` in front. macOS and Linux only for now:
     * Windows needs a different mechanism, so there the command is returned unchanged.
     */
    fun wrap(command: List<String>, windows: Boolean = isWindows()): List<String> =
        if (lowPriority && !windows) listOf("nice", "-n", "10") + command else command

    companion object {
        fun from(prefs: Preferences) = CpuLimit(prefs.cpuThreads, prefs.lowPriority)
        fun cpuCores(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        private fun isWindows() = System.getProperty("os.name").lowercase().contains("win")

        /** Thread choices for the menu: 0 means all cores, then half, a quarter and one core. */
        fun choices(cores: Int = cpuCores()): List<Int> =
            (listOf(0, cores / 2, cores / 4, 1).filter { it == 0 || it in 1 until cores }).distinct()

        fun label(threads: Int, cores: Int = cpuCores()): String =
            if (threads <= 0 || threads >= cores) "All cores ($cores)" else "$threads of $cores cores"
    }
}
