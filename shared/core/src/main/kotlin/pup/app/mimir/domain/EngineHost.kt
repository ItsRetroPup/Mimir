package pup.app.mimir.domain

import java.nio.file.Path

/** What the engine needs from the app around it: saved keys, the CPU setting and a place to keep organiser recovery journals. */
interface EngineHost {
    /** The imported Switch prod.keys file (may not exist yet). */
    val keys: Path
    /** How hard converters may work the computer, read fresh at the start of each job. */
    fun cpuLimit(): CpuLimit
    /** Folder where organiser recovery journals are written. */
    val journalDirectory: Path
    /** Save the organiser's progress so a crash can be recovered. */
    fun writeJournal(path: Path, actions: List<Action>)
}
