package pup.app.mimir.desktop

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WorkQueue(private val storage: AppStorage, private val engine: ExecutionEngine) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _jobs = MutableStateFlow(storage.loadJobs())
    val jobs: StateFlow<List<JobRecord>> = _jobs.asStateFlow()
    @Volatile private var stopAfter = false
    @Volatile private var immediateStop = false
    @Volatile private var activeToken: StopToken? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    init { scope.launch { for (signal in wake) drain() } }
    val busy: Boolean get() = _jobs.value.any { it.status in setOf(JobStatus.Queued, JobStatus.Running) }
    suspend fun enqueue(items: List<WorkItem>) = mutex.withLock {
        val active = _jobs.value.filter { it.status in setOf(JobStatus.Queued, JobStatus.Running) }.flatMap { it.item.claims }.toMutableSet()
        for (item in items) {
            require(item.claims.none { claim -> active.any { other ->
                claim == other || claim.startsWith(other + java.io.File.separator) || other.startsWith(claim + java.io.File.separator)
            } }) { "${item.title} overlaps another queued job. Finish it before scanning again." }
            require(engine.runtime.availability(item.tool) == null) { engine.runtime.availability(item.tool).orEmpty() }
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
            try {
                val bytes = engine.execute(next.item, token) { value, phase ->
                    synchronized(this) { _jobs.value = _jobs.value.map { if (it.item.id == next.item.id) it.copy(progress = value, phase = phase) else it } }
                }
                mutex.withLock { update(next.item.id) { it.copy(status = JobStatus.Completed, phase = "Complete", progress = 1f, outputBytes = bytes, finishedAt = System.currentTimeMillis()) } }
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
