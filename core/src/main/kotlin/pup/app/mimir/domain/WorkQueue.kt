package pup.app.mimir.domain

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.file.Files
import java.nio.file.Path

class WorkQueue(private val storage: JobStore, private val engine: JobExecutor) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _jobs = MutableStateFlow(storage.loadJobs())
    val jobs: StateFlow<List<JobRecord>> = _jobs.asStateFlow()
    /** Lifetime totals. Kept apart from job history, so clearing history never resets them. */
    private val _stats = MutableStateFlow(initialStats())
    val stats: StateFlow<UsageStats> = _stats.asStateFlow()
    @Volatile private var stopAfter = false
    @Volatile private var immediateStop = false
    @Volatile private var activeToken: StopToken? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    init { scope.launch { for (signal in wake) drain() } }
    // Tools that shrink files. Decompression, organising and patching are not "space saved".
    private fun savesSpace(tool: DesktopTool) = tool !in setOf(DesktopTool.Organizer, DesktopTool.Patch, DesktopTool.Nsp, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create, DesktopTool.ChdExtract, DesktopTool.ChdMerge, DesktopTool.RvzRestore)
    private fun initialStats(): UsageStats {
        if (storage.hasStats()) return storage.loadStats()
        // First run with stats: start from jobs already in history so nothing is lost.
        return _jobs.value.filter { it.status == JobStatus.Completed && savesSpace(it.item.tool) }
            .fold(UsageStats(System.currentTimeMillis())) { acc, job -> acc.record(job.item.tool.name, 1, job.item.inputBytes - job.outputBytes) }
    }
    private fun recordStats(item: WorkItem, outputBytes: Long) {
        if (!savesSpace(item.tool)) return
        synchronized(_stats) {
            val updated = _stats.value.record(item.tool.name, 1, item.inputBytes - outputBytes)
            // Stats are a convenience: a failed save must never turn a finished job into a failure.
            runCatching { storage.saveStats(updated) }
            _stats.value = updated
        }
    }
    fun resetStats() = synchronized(_stats) {
        val fresh = UsageStats(System.currentTimeMillis())
        runCatching { storage.saveStats(fresh) }
        _stats.value = fresh
    }
    /**
     * Delete work folders (".mimir-*") left behind when the app was killed mid-job. Only looks next
     * to outputs of jobs marked Interrupted, and runs at startup before anything is running.
     */
    fun sweepLeftovers(): Int {
        var removed = 0
        _jobs.value.filter { it.status == JobStatus.Interrupted }
            .mapNotNull { runCatching { Path.of(it.item.target).parent }.getOrNull() }.distinct()
            .filter { Files.isDirectory(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }.forEach { directory ->
                val leftovers = runCatching { Files.list(directory).use { s -> s.filter { it.fileName.toString().startsWith(".mimir-") && Files.isDirectory(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }.toList() } }.getOrDefault(emptyList())
                leftovers.forEach { leftover ->
                    // Files.walk does not follow symbolic links, so this stays inside the work folder.
                    runCatching { Files.walk(leftover).use { s -> s.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }; removed++ }
                }
            }
        return removed
    }
    val busy: Boolean get() = _jobs.value.any { it.status in setOf(JobStatus.Queued, JobStatus.Running) }
    suspend fun enqueue(items: List<WorkItem>) = mutex.withLock {
        val active = _jobs.value.filter { it.status in setOf(JobStatus.Queued, JobStatus.Running) }.flatMap { it.item.claims }.toMutableSet()
        for (item in items) {
            require(item.claims.none { claim -> active.any { other ->
                claim == other || claim.startsWith(other + java.io.File.separator) || other.startsWith(claim + java.io.File.separator)
            } }) { "${item.title} overlaps another queued job. Finish it before scanning again." }
            require(engine.availability(item.tool) == null) { engine.availability(item.tool).orEmpty() }
            active += item.claims
        }
        mutate { it + items.map { item -> JobRecord(item) } }
        wake.trySend(Unit)
    }
    private suspend fun drain() {
        while (currentCoroutineContext().isActive) {
            val next = mutex.withLock {
                if (stopAfter) return
                _jobs.value.firstOrNull { it.status == JobStatus.Queued }?.also { record ->
                    update(record.item.id) { it.copy(status = JobStatus.Running, phase = "Checking files") }
                }
            } ?: return
            val token = StopToken(); activeToken = token
            if (immediateStop) token.cancelled = true
            // chdman and friends report progress many times a second. Only pass on real changes
            // (new phase, or at least 1% further) so the UI isn't rebuilt for every line.
            var lastPhase = ""; var lastValue = -1f
            try {
                val bytes = engine.execute(next.item, token) { value, phase ->
                    val current = value ?: -1f
                    val send = synchronized(token) {
                        (phase != lastPhase || (current < 0f) != (lastValue < 0f) || current - lastValue >= 0.01f || current == 1f)
                            .also { if (it) { lastPhase = phase; lastValue = current } }
                    }
                    if (send) synchronized(this) { _jobs.value = _jobs.value.map { if (it.item.id == next.item.id) it.copy(progress = value, phase = phase) else it } }
                }
                mutex.withLock { update(next.item.id) { it.copy(status = JobStatus.Completed, phase = "Complete", progress = 1f, outputBytes = bytes, finishedAt = System.currentTimeMillis()) } }
                recordStats(next.item, bytes)
            } catch (e: Throwable) {
                // Catch serious errors too (e.g. OutOfMemoryError). Otherwise this loop would die
                // and the queue would silently stop running jobs until the app restarts.
                if (e is CancellationException) throw e
                val message = if (e is OutOfMemoryError) "Ran out of memory while processing this file. Originals were kept." else e.message.orEmpty()
                mutex.withLock { update(next.item.id) { it.copy(status = if (e is WorkStopped) JobStatus.Cancelled else JobStatus.Failed,
                    phase = if (e is WorkStopped) "Cancelled" else "Failed", progress = null, message = message, finishedAt = System.currentTimeMillis()) } }
            } finally { activeToken = null }
        }
    }
    private fun update(id: String, transform: (JobRecord) -> JobRecord) {
        mutate { jobs -> jobs.map { if (it.item.id == id) transform(it) else it } }
    }
    private fun mutate(transform: (List<JobRecord>) -> List<JobRecord>) {
        synchronized(this) {
            val updated = transform(_jobs.value)
            storage.saveJobs(updated); _jobs.value = updated
        }
    }
    fun stopNow() { immediateStop = true; stopAfter = true; activeToken?.cancelled = true }
    fun stopAfterCurrent() { stopAfter = true }
    suspend fun resume() = mutex.withLock {
        immediateStop = false; stopAfter = false; wake.trySend(Unit)
    }
    suspend fun cancelWaiting() = mutex.withLock {
        mutate { jobs -> jobs.map { if (it.status == JobStatus.Queued) it.copy(status = JobStatus.Cancelled, phase = "Cancelled") else it } }
    }
    suspend fun clearFinished() = mutex.withLock {
        mutate { jobs -> jobs.filter { it.status in setOf(JobStatus.Queued, JobStatus.Running) } }
    }
    override fun close() { stopNow(); scope.cancel() }
}
