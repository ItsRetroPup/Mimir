package pup.app.mimir.desktop

import kotlinx.serialization.Serializable
import pup.app.mimir.domain.*
import java.nio.file.Path
import java.util.UUID

@Serializable
enum class DesktopTool(val title: String, val hint: String, val extension: String = "") {
    Organizer("Multi-disc Organizer", "Bring every disc together with a frontend-ready playlist."),
    Archive("RomZipper", "Archive cartridge ROMs as ZIP or 7z.", "zip"),
    Chd("CHDMan", "Compress disc images without losing game data.", "chd"),
    Rvz("Dolphin RVZ", "Prepare smaller GameCube and Wii images.", "rvz"),
    Zcci("Azahar ZCCI", "Compress decrypted Nintendo 3DS cartridge images.", "zcci"),
    Nsz("NSP → NSZ", "Compress Switch packages with block compression.", "nsz"),
    Nsp("NSZ → NSP", "Decompress Switch packages for NSP compatibility.", "nsp"),
    Xiso("Xbox XISO", "Remove Redump padding while preserving the game partition.", "iso"),
    Patch("ROM Patcher", "Apply an IPS, UPS or BPS patch to a plain or zipped ROM.");

    val converter: ConverterTool? get() = when (this) {
        Chd -> ConverterTool.Chd; Rvz -> ConverterTool.DolphinRvz; Zcci -> ConverterTool.AzaharZcci
        Nsz -> ConverterTool.NspNsz; Nsp -> ConverterTool.NszNsp; Xiso -> ConverterTool.XboxXiso
        else -> null
    }
}

@Serializable
data class Stamp(val size: Long, val modified: Long, val key: String)
@Serializable
data class Action(val kind: String, val source: String = "", val target: String, val text: String = "")
@Serializable
data class WorkItem(
    val id: String = UUID.randomUUID().toString(),
    val tool: DesktopTool,
    val title: String,
    val source: String,
    val target: String,
    val stamps: Map<String, Stamp>,
    val actions: List<Action> = emptyList(),
    val tracks: List<String> = emptyList(),
    val patch: String? = null,
    val format: String = "zip",
    val discMode: String = "createcd",
    val deleteSource: Boolean = false,
    val overwrite: Boolean = false,
    val targetStamp: Stamp? = null,
    val warnings: List<String> = emptyList(),
) {
    val inputBytes: Long get() = stamps.filterKeys { it != patch }.values.sumOf { it.size }
    val workspaceBytes: Long get() = if (tool == DesktopTool.Organizer) 0 else
        inputBytes * (if (tool in setOf(DesktopTool.Rvz, DesktopTool.Zcci)) 2 else 1) + 64L * 1024 * 1024
    val claims: Set<String> get() = (stamps.keys + actions.flatMap { listOf(it.source, it.target) } + target)
        .filter { it.isNotBlank() }.map { Path.of(it).toAbsolutePath().normalize().toString().let { path -> if (caseSensitiveFiles) path else path.lowercase() } }.toSet()
}
/** Linux file systems treat Game.iso and game.iso as different files; Windows and macOS do not. */
private val caseSensitiveFiles = System.getProperty("os.name").lowercase().contains("linux")
@Serializable
enum class JobStatus { Queued, Running, Completed, Failed, Cancelled, Interrupted }
@Serializable
data class JobRecord(
    val item: WorkItem,
    val status: JobStatus = JobStatus.Queued,
    val phase: String = "Waiting",
    val progress: Float? = null,
    val message: String = "",
    val outputBytes: Long = 0,
    val finishedAt: Long? = null,
)
data class Preview(val items: List<WorkItem>, val notices: List<String>, val scannedFiles: Int)
data class ScanOptions(
    val tool: DesktopTool,
    val root: Path,
    val output: Path? = null,
    val format: RomArchiveFormat = RomArchiveFormat.Zip,
    val preset: FrontendPreset = FrontendPreset.Other,
    val chdSystem: ChdSystem = ChdSystem.PlayStation1,
    val ps2Mode: ChdDiscType = ChdDiscType.Dvd,
    val deleteSource: Boolean = false,
    val patch: Path? = null,
)
class WorkStopped : RuntimeException("Stopped by user. Originals were kept.")
class StopToken {
    @Volatile var cancelled = false
    fun check() { if (cancelled || Thread.currentThread().isInterrupted) throw WorkStopped() }
}
