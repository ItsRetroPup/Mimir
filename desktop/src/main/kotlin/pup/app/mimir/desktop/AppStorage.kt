package pup.app.mimir.desktop

import pup.app.mimir.domain.*

import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import pup.app.mimir.domain.ToolUsage
import pup.app.mimir.domain.UsageStats
import java.nio.file.*

@Serializable
data class Preferences(val theme: String = "system", val skippedVersion: String = "", val checkUpdates: Boolean = true,
    /** 0 = let converters use every core. */ val cpuThreads: Int = 0, val lowPriority: Boolean = false,
    /** False until the first-run wizard has been finished or skipped. */ val onboarded: Boolean = false,
    /** Where the user keeps their ROMs; pre-fills the folder field of every tool. */ val romFolder: String = "",
    /** What tools do when an output already exists. */ val conflictPolicy: ConflictPolicy = ConflictPolicy.Ask,
    /** Output-path pattern for converters; blank = each tool's usual place. */ val outputTemplate: String = "",
    /** Region order for the one-game-per-title advice, best first. */ val regionOrder: String = "USA, Europe, Japan, World")

@Serializable
data class ToolStatFile(val games: Int = 0, val spaceSavedBytes: Long = 0)
@Serializable
data class StatsFile(val sinceMillis: Long, val tools: Map<String, ToolStatFile> = emptyMap())

class AppStorage(val directory: Path = defaultDirectory()) : JobStore, EngineHost {
    companion object {
        fun defaultDirectory(): Path {
            val os = System.getProperty("os.name").lowercase()
            val home = Path.of(System.getProperty("user.home"))
            return when {
                os.contains("win") -> Path.of(System.getenv("LOCALAPPDATA") ?: home.resolve("AppData/Local").toString(), "Mimir")
                os.contains("mac") -> home.resolve("Library/Application Support/Mimir")
                else -> Path.of(System.getenv("XDG_DATA_HOME") ?: home.resolve(".local/share").toString(), "mimir")
            }
        }
    }
    /** Set when the job history could not be read and was moved aside; the UI tells the user. */
    @Volatile var corruptHistory: Path? = null
        private set
    override val keys: Path get() = directory.resolve("keys/prod.keys")
    override val journalDirectory: Path get() = directory
    /** Hashes remembered between scans. Safe to delete at any time. */
    val hashCachePath: Path get() = directory.resolve("hash-cache.json")
    /** Where the DAT files you import are kept. */
    val datDirectory: Path get() = directory.resolve("dats")
    /** The record of the last "rename to official names", used by Undo. */
    val renameJournalPath: Path get() = directory.resolve("last-rename.jsonl")
    override fun cpuLimit(): CpuLimit = CpuLimit.from(loadPreferences())
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    init { SafeFiles.privateDirectory(SafeFiles.checked(directory)) }
    @Synchronized private fun write(path: Path, contents: String) {
        val temp = Files.createTempFile(directory, ".state-", ".tmp")
        try {
            Files.writeString(temp, contents); SafeFiles.force(temp)
            try { Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(temp) }
    }
    override fun loadJobs(): List<JobRecord> {
        val file = directory.resolve("jobs.json")
        if (!Files.exists(file)) return emptyList()
        return try { json.decodeFromString<List<JobRecord>>(Files.readString(file)).map {
            if (it.status in setOf(JobStatus.Running, JobStatus.Queued)) it.copy(status = JobStatus.Interrupted, phase = "Review and scan again", progress = null) else it
        } } catch (e: Exception) {
            // History is a convenience, never a reason to block startup: set the unreadable file
            // aside for recovery and start with an empty list.
            val backup = directory.resolve("jobs.json.corrupt-${System.currentTimeMillis()}")
            runCatching { Files.move(file, backup) }
            corruptHistory = backup
            emptyList()
        }
    }
    override fun hasStats(): Boolean = Files.exists(directory.resolve("stats.json"))
    override fun loadStats(): UsageStats = runCatching {
        val file = json.decodeFromString<StatsFile>(Files.readString(directory.resolve("stats.json")))
        UsageStats(file.sinceMillis, file.tools.mapValues { ToolUsage(it.value.games, it.value.spaceSavedBytes) })
    }.getOrElse { UsageStats(System.currentTimeMillis()) }
    override fun saveStats(stats: UsageStats) = write(directory.resolve("stats.json"),
        json.encodeToString(StatsFile(stats.sinceMillis, stats.tools.mapValues { ToolStatFile(it.value.games, it.value.spaceSavedBytes) })))
    override fun saveJobs(jobs: List<JobRecord>) = write(directory.resolve("jobs.json"), json.encodeToString(jobs))
    override fun writeJournal(path: Path, actions: List<Action>) = write(path, json.encodeToString(actions))
    fun recoveryJournals(): List<Path> = Files.list(directory).use { it.filter { p -> p.fileName.toString().startsWith("organiser-") }.toList() }
    fun loadPreferences(): Preferences = runCatching { json.decodeFromString<Preferences>(Files.readString(directory.resolve("preferences.json"))) }.getOrDefault(Preferences())
    fun savePreferences(prefs: Preferences) = write(directory.resolve("preferences.json"), json.encodeToString(prefs))
    val titleKeys: Path get() = directory.resolve("keys/titlekeys.txt")
    fun importKeys(source: Path) = importPrivate(source, keys) { text ->
        require(text.lineSequence().any { Regex("""^\s*[a-zA-Z0-9_]+\s*=\s*[a-fA-F0-9]+\s*$""").matches(it) }) { "This does not look like a prod.keys file." }
    }
    /** Title keys are one `rightsId|titleKey|name` line each, with 32 hex characters for both keys. */
    fun importTitleKeys(source: Path) = importPrivate(source, titleKeys) { text ->
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        val entry = Regex("""^[a-fA-F0-9]{32}\|[a-fA-F0-9]{32}(\|[^|\r\n]*)?$""")
        require(lines.isNotEmpty() && lines.all { entry.matches(it) }) { "This does not look like a titlekeys.txt file. Each line must be rightsId|titleKey|name with 32 hex characters for both keys." }
    }
    /** Same safety checks for every key file: size limit, validated contents, private folder and owner-only permissions. */
    private fun importPrivate(source: Path, destination: Path, validate: (String) -> Unit) {
        require(Files.size(source) in 1..1024 * 1024) { "Choose a non-empty file smaller than 1 MiB." }
        val text = Files.readString(SafeFiles.checked(source))
        validate(text)
        SafeFiles.privateDirectory(destination.parent)
        val temp = Files.createTempFile(destination.parent, ".keys-", ".tmp")
        try {
            Files.writeString(temp, text)
            runCatching { Files.setPosixFilePermissions(temp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
            Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
    }
}
