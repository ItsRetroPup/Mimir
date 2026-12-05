package pup.app.mimir.domain

data class RomEntry(
    val relativePath: String,
    val fileName: String,
    val sourcePath: String = relativePath,
    val sizeBytes: Long = 0L,
)

data class VitaApp(
    val titleId: String,
    val title: String,
    val sourcePath: String,
)

enum class VitaShortcutFormat(
    val extension: String,
    val displayName: String,
) {
    Psvita(extension = "psvita", displayName = ".psvita"),
    Dpt(extension = "dpt", displayName = ".dpt"),
}

enum class ToolMode(val displayName: String) {
    MultiDiscOrganizer("Multi-disc Organizer"),
    RomZipper("RomZipper"),
    Converter("Converter Tools"),
    VitaAppIds("Vita App IDs"),
    EsDeSystems("ES-DE Systems"),
    RomPatcher("ROM Patcher"),
}

/** How a converter runs on the device. */
sealed interface ConverterBackend {
    /** A bundled ARM64 executable in the app's native library directory. */
    data class NativeExecutable(val fileName: String) : ConverterBackend

    /** The NSZ Python package running in the embedded Chaquopy runtime (NSZ to NSP and NSP to NSZ). */
    data object EmbeddedPython : ConverterBackend

    /** Kotlin code that streams the source and replaces it under the same name. */
    data object InPlaceKotlin : ConverterBackend
}

enum class ConverterTool(
    val displayName: String,
    val sourceExtensions: Set<String>,
    val outputExtension: String,
    /** Folder names this tool scans, matched loosely by [SystemFolders]. */
    val folderAliases: Set<String>,
    val backend: ConverterBackend,
    /** Short output label shown on queued conversions. */
    val badge: String,
) {
    Chd(
        displayName = "CHDMan",
        sourceExtensions = emptySet(),
        outputExtension = "chd",
        folderAliases = emptySet(),
        backend = ConverterBackend.NativeExecutable("libchdman.so"),
        badge = "CHD",
    ),
    DolphinRvz(
        displayName = "Dolphin RVZ",
        sourceExtensions = setOf("iso"),
        outputExtension = "rvz",
        folderAliases = setOf(
            "gamecube", "gc", "gcn", "ngc", "nintendo gamecube", "nintendo - gamecube",
            "wii", "nintendo wii", "nintendo - wii",
        ),
        backend = ConverterBackend.NativeExecutable("libdolphintool.so"),
        badge = "RVZ",
    ),
    AzaharZcci(
        displayName = "Azahar ZCCI",
        sourceExtensions = setOf("3ds", "cci"),
        outputExtension = "zcci",
        folderAliases = setOf(
            "3ds", "n3ds", "new 3ds", "nintendo 3ds", "new nintendo 3ds",
            "nintendo - nintendo 3ds", "nintendo - new nintendo 3ds",
        ),
        backend = ConverterBackend.NativeExecutable("libazahar.so"),
        badge = "ZCCI",
    ),
    NszNsp(
        displayName = "NSZ to NSP",
        sourceExtensions = setOf("nsz"),
        outputExtension = "nsp",
        folderAliases = setOf("switch", "nsw", "nintendo switch", "nintendo - nintendo switch"),
        backend = ConverterBackend.EmbeddedPython,
        badge = "NSP",
    ),
    NspNsz(
        displayName = "NSP to NSZ",
        sourceExtensions = setOf("nsp"),
        outputExtension = "nsz",
        folderAliases = setOf("switch", "nsw", "nintendo switch", "nintendo - nintendo switch"),
        backend = ConverterBackend.EmbeddedPython,
        badge = "NSZ",
    ),
    XciXcz(
        displayName = "XCI to XCZ",
        sourceExtensions = setOf("xci"),
        outputExtension = "xcz",
        folderAliases = setOf("switch", "nsw", "nintendo switch", "nintendo - nintendo switch"),
        backend = ConverterBackend.EmbeddedPython,
        badge = "XCZ",
    ),
    XczXci(
        displayName = "XCZ to XCI",
        sourceExtensions = setOf("xcz"),
        outputExtension = "xci",
        folderAliases = setOf("switch", "nsw", "nintendo switch", "nintendo - nintendo switch"),
        backend = ConverterBackend.EmbeddedPython,
        badge = "XCI",
    ),
    XboxXiso(
        displayName = "Xbox XISO",
        sourceExtensions = setOf("iso"),
        outputExtension = "iso",
        folderAliases = setOf("xbox", "ogxbox", "original xbox", "xbox original", "microsoft xbox", "microsoft - xbox"),
        backend = ConverterBackend.InPlaceKotlin,
        badge = "XISO",
    ),
    ;

    /** True when the converted image replaces its source under the same name. */
    val replacesSource: Boolean get() = backend == ConverterBackend.InPlaceKotlin

    /** Every converter can delete its originals except Xbox XISO, which already rewrites the image in place. */
    val canDeleteOriginals: Boolean get() = !replacesSource

    /** True when the tool needs the user's imported prod.keys: both Switch NSZ converters do. */
    val needsProdKeys: Boolean get() = backend == ConverterBackend.EmbeddedPython
}

enum class ChdDiscType(
    val displayName: String,
    val commandName: String,
) {
    Cd(displayName = "CD", commandName = "createcd"),
    Dvd(displayName = "DVD", commandName = "createdvd"),
}

enum class ChdSystem(
    val displayName: String,
    val supportedExtensions: Set<String>,
    /** Folder names this system scans, matched loosely by [SystemFolders]. */
    val folderAliases: Set<String>,
    /** Disc images people keep for this system that CHDMan can't read, counted so a scan can say why they were left out. */
    val unconvertibleExtensions: Set<String> = emptySet(),
) {
    Dreamcast(
        displayName = "Dreamcast",
        supportedExtensions = setOf("gdi", "cue", "iso"),
        folderAliases = setOf("dreamcast", "dc", "sega dreamcast", "sega - dreamcast"),
        // DiscJuggler images: chdman has no reader for them, but Flycast and Redream play them directly.
        unconvertibleExtensions = setOf("cdi"),
    ),
    PlayStation1(
        displayName = "PS1",
        supportedExtensions = setOf("cue", "iso"),
        folderAliases = setOf("ps1", "psx", "psone", "playstation", "playstation 1", "sony playstation", "sony - playstation"),
    ),
    PlayStation2(
        displayName = "PS2",
        supportedExtensions = setOf("iso"),
        folderAliases = setOf("ps2", "playstation 2", "sony playstation 2", "sony - playstation 2"),
    ),
    PlayStation3(
        displayName = "PS3",
        supportedExtensions = setOf("iso"),
        folderAliases = setOf("ps3", "playstation 3", "sony playstation 3", "sony - playstation 3"),
    ),
    SegaCd(
        displayName = "Sega CD",
        supportedExtensions = setOf("cue", "iso"),
        folderAliases = setOf("sega cd", "segacd", "mega cd", "megacd", "sega mega cd", "sega - mega cd & sega cd"),
    ),
    SegaSaturn(
        displayName = "Sega Saturn",
        supportedExtensions = setOf("cue", "iso"),
        folderAliases = setOf("saturn", "sega saturn", "sega - saturn"),
    ),
    PlayStationPortable(
        displayName = "PSP",
        supportedExtensions = setOf("iso"),
        folderAliases = setOf("psp", "playstation portable", "sony psp", "sony - playstation portable"),
    ),
}

/** PSP and PS3 are DVD-sized and the CD-era systems are CDs; PS2 depends on the emulator. */
fun ChdSystem.discType(ps2DiscType: ChdDiscType): ChdDiscType = when (this) {
    ChdSystem.PlayStation2 -> ps2DiscType
    ChdSystem.PlayStation3, ChdSystem.PlayStationPortable -> ChdDiscType.Dvd
    else -> ChdDiscType.Cd
}

data class DiscMatch(
    val title: String,
    val discNumber: Int,
)

data class DiscGameSet(
    val title: String,
    val parentPath: String,
    val entries: List<RomEntry>,
)

data class ScanResult(
    val totalFiles: Int,
    val allEntries: List<RomEntry>,
    val discSets: List<DiscGameSet>,
)

enum class RomArchiveFormat(val extension: String, val displayName: String) {
    Zip("zip", "ZIP"),
    SevenZip("7z", "7z"),
}

sealed interface FileOperation {
    data class CreateDirectory(val relativePath: String) : FileOperation
    data class MoveFile(val sourcePath: String, val targetPath: String) : FileOperation
    data class WriteTextFile(val relativePath: String, val contents: String) : FileOperation
    /** Sets an existing file aside under [backupPath] so something else can take its place. Undone by moving it back. */
    data class RetireFile(val relativePath: String, val backupPath: String) : FileOperation
    /** Deletes a file that [RetireFile] set aside, once everything else in the change has succeeded. */
    data class DiscardFile(val relativePath: String) : FileOperation
    data class ZipFile(
        val sourcePath: String,
        val targetPath: String,
        val archiveEntryName: String,
        val format: RomArchiveFormat = RomArchiveFormat.Zip,
    ) : FileOperation
    data class ConvertToChd(
        val sourcePath: String,
        val targetPath: String,
        val system: ChdSystem,
        val discType: ChdDiscType,
        val deleteOriginalFiles: Boolean,
    ) : FileOperation
    data class ConvertWithTool(
        val sourcePath: String,
        val targetPath: String,
        val tool: ConverterTool,
        /** Remove the source once the converted file is written. */
        val deleteOriginalFile: Boolean = false,
    ) : FileOperation
}

data class PlannedChange(
    val title: String,
    val sourceFiles: List<String>,
    val targetFiles: List<String>,
    val detailLabel: String,
    val detailPath: String,
    val operations: List<FileOperation>,
    val sourceSizeBytes: Long = 0L,
    /** A matching output is already in the source folder and will be replaced if selected. */
    val targetAlreadyExists: Boolean = false,
)

data class OperationPlan(
    val mode: ToolMode,
    val preset: FrontendPreset? = null,
    val changes: List<PlannedChange>,
    val operations: List<FileOperation>,
    val conflicts: List<String>,
    /** A note shown under the setup panel after a scan, even when there are changes to preview. */
    val notice: String? = null,
) {
    /** How many changes were fully applied once the first [completedOperations] operations ran. */
    fun completedChanges(completedOperations: Int): Int {
        var remaining = completedOperations
        return changes.takeWhile { change ->
            remaining -= change.operations.size
            remaining >= 0
        }.size
    }

    fun forSelectedChanges(selectedDetailPaths: Set<String>): OperationPlan {
        val selectedChanges = changes.filter { it.detailPath in selectedDetailPaths }
        return copy(
            changes = selectedChanges,
            operations = selectedChanges.flatMap(PlannedChange::operations),
        )
    }
}
