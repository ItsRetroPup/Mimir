package pup.app.mimir.domain

/** Where the queue keeps its job history and usage totals, so they survive a restart. Each app supplies its own. */
interface JobStore {
    fun loadJobs(): List<JobRecord>
    fun saveJobs(jobs: List<JobRecord>)
    fun hasStats(): Boolean
    fun loadStats(): UsageStats
    fun saveStats(stats: UsageStats)
}

/** Whatever actually does the work for one queued job. The desktop one runs real files; Android will copy through the cache. */
interface JobExecutor {
    /** Runs the job and returns the size in bytes of the output. [progress] gets a 0..1 value (or null if unknown) and a phase label. */
    fun execute(item: WorkItem, token: StopToken, progress: (Float?, String) -> Unit): Long
    /** Null when the tool can run, otherwise a message to show the user. */
    fun availability(tool: DesktopTool): String?
}
