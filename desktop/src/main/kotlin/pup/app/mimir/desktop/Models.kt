package pup.app.mimir.desktop

import pup.app.mimir.domain.*
import java.nio.file.Path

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
    val nsz: NszOptions = NszOptions(),
    /** Organiser: also reorganise games that already have a playlist beside their discs. */
    val replacePlaylists: Boolean = false,
    /** What to do when an output already exists. */
    val conflictPolicy: ConflictPolicy = ConflictPolicy.Ask,
    /** Where converted files go, relative to the output folder (see [OutputTemplate]). Blank keeps each tool's usual place. */
    val outputTemplate: String = "",
    /** When set, only these files (full paths) are planned. Used by the Library to run a tool on the games you ticked. */
    val only: Set<String>? = null,
)
