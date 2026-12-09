package pup.app.mimir.domain

import kotlinx.serialization.Serializable
import java.nio.file.Path
import java.util.UUID

@Serializable
enum class DesktopTool(val title: String, val hint: String, val extension: String = "") {
    Organizer("Multi-disc Organizer", "Bring every disc together with a frontend-ready playlist."),
    Archive("RomZipper", "Archive cartridge ROMs as ZIP or 7z.", "zip"),
    Chd("CHDMan", "Compress disc images without losing game data.", "chd"),
    ChdExtract("CHD → disc image", "Turn a CHD back into CUE/BIN or ISO files, in a new folder.", ""),
    ChdUpgrade("Upgrade CHD", "Rewrite older CHD files (version 1 to 4) in the current version 5 format.", "chd"),
    ChdMerge("Merge CUE/BIN", "Join a CUE sheet with one BIN per track into a single BIN and CUE, in a new folder.", ""),
    Rvz("Dolphin RVZ", "Prepare smaller GameCube and Wii images.", "rvz"),
    RvzRestore("RVZ → ISO", "Turn RVZ files back into full ISO images.", "iso"),
    Zcci("Azahar ZCCI", "Compress decrypted Nintendo 3DS cartridge images.", "zcci"),
    Nsz("NSP → NSZ", "Compress Switch packages with block compression.", "nsz"),
    Nsp("NSZ → NSP", "Decompress Switch packages for NSP compatibility.", "nsp"),
    Xiso("Xbox XISO", "Remove Redump padding while preserving the game partition.", "iso"),
    Extract("Extract", "Unpack an NSP or NSZ into its files, in a new folder. Nothing is overwritten.", ""),
    Create("Create NSP", "Pack the files in a folder (NCAs, tickets, certificates) into one NSP.", "nsp"),
    Verify("Verify", "Check Switch packages are complete and uncorrupted. Nothing is written."),
    Patch("ROM Patcher", "Apply an IPS, UPS or BPS patch to a plain or zipped ROM.");

    /** The two Switch tools share one sidebar entry ("Switch Tools") and show as tabs. */
    val inSwitchTools: Boolean get() = this == Nsz || this == Nsp || this == Verify || this == Extract || this == Create

    /** The three CHDMan jobs share one sidebar entry ("CHDMan") and show as tabs. */
    val inChdTools: Boolean get() = this == Chd || this == ChdExtract || this == ChdUpgrade || this == ChdMerge

    /** The two Dolphin jobs share one sidebar entry and show as tabs. */
    val inRvzTools: Boolean get() = this == Rvz || this == RvzRestore

    /** The sidebar entry this tool lives under: itself, or the first tool of its tab group. */
    val navEntry: DesktopTool get() = when { inSwitchTools -> Nsz; inChdTools -> Chd; inRvzTools -> Rvz; else -> this }

    /** Tools whose job is to make files smaller, so "input minus output" counts as space saved. */
    val savesSpace: Boolean get() = this !in setOf(Organizer, Patch, Nsp, Verify, Extract, Create, ChdExtract, ChdMerge, RvzRestore)

    /** Tools that write one converted file per game, so an output-path pattern makes sense for them. */
    val usesOutputTemplate: Boolean get() = this in setOf(Archive, Chd, ChdUpgrade, Rvz, RvzRestore, Zcci, Nsz, Nsp, Xiso)

    val converter: ConverterTool? get() = when (this) {
        Chd -> ConverterTool.Chd; Rvz -> ConverterTool.DolphinRvz; Zcci -> ConverterTool.AzaharZcci
        Nsz -> ConverterTool.NspNsz; Nsp -> ConverterTool.NszNsp; Xiso -> ConverterTool.XboxXiso
        else -> null
    }
}

/** Settings for NSP → NSZ compression. The defaults match what Mimir used before these were adjustable. */
@Serializable
data class NszOptions(
    val mode: String = "block",          // "block" (random access, Eden/Ryujinx friendly) or "solid" (smaller)
    val level: Int = 18,                 // zstd level 1-22
    val blockExponent: Int = 20,         // block size = 2^n bytes (block mode only); 20 = 1 MiB
    val threads: Int = 0,                // 0 = automatic
    val longDistance: Boolean = false,   // zstd long-distance matching: smaller, more memory
    val fixPadding: Boolean = false,     // rewrite PFS0 padding to the nxdumptool/no-intro standard
)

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
    val nsz: NszOptions = NszOptions(),
    val deleteSource: Boolean = false,
    val overwrite: Boolean = false,
    val targetStamp: Stamp? = null,
    val warnings: List<String> = emptyList(),
    /** When the source is a .zip or .7z: the disc image inside it that the converter should read. */
    val archiveEntry: String? = null,
    /** Total size once the archive is unpacked, so the free-space check can allow for it. */
    val unpackedBytes: Long = 0,
) {
    val inputBytes: Long get() = stamps.filterKeys { it != patch }.values.sumOf { it.size }
    val workspaceBytes: Long get() = if (tool == DesktopTool.Organizer) 0 else
        inputBytes * (when (tool) { DesktopTool.Rvz, DesktopTool.Zcci -> 2L; DesktopTool.ChdExtract, DesktopTool.RvzRestore -> 3L; DesktopTool.ChdMerge -> 1L; else -> 1L }) + 64L * 1024 * 1024 + unpackedBytes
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
class WorkStopped : RuntimeException("Stopped by user. Originals were kept.")
class StopToken {
    @Volatile var cancelled = false
    fun check() { if (cancelled || Thread.currentThread().isInterrupted) throw WorkStopped() }
}
