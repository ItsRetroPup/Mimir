package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import pup.app.mimir.domain.ChdPlanner
import pup.app.mimir.domain.ChdSystem
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.RomEntry
import pup.app.mimir.domain.SystemFolders
import pup.app.mimir.domain.TextFiles
import pup.app.mimir.domain.ThreeDsRom
import pup.app.mimir.domain.ThreeDsRomState
import pup.app.mimir.domain.ParamSfoParser
import pup.app.mimir.domain.VitaApp
import pup.app.mimir.domain.VitaShortcutFormat

class RomTreeRepository(private val context: Context) {
    data class StorageInfo(val totalBytes: Long, val freeBytes: Long)

    enum class VolumeKind { Internal, SdCard }

    data class VolumeSpace(val kind: VolumeKind, val info: StorageInfo)

    /**
     * Free space on the device's shared storage and, when one is inserted, its SD card. Each
     * mounted volume gets an app-specific directory, so the SD card is the first removable one.
     */
    fun deviceVolumes(): List<VolumeSpace> = buildList {
        primaryStorageInfo()?.let { add(VolumeSpace(VolumeKind.Internal, it)) }
        val sdRoot = runCatching {
            context.getExternalFilesDirs(null)
                .drop(1)
                .filterNotNull()
                .firstOrNull { Environment.isExternalStorageRemovable(it) && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
                ?.path
                ?.substringBefore("/Android/")
        }.getOrNull()
        sdRoot?.let { path ->
            runCatching {
                val stat = StatFs(path)
                StorageInfo(totalBytes = stat.totalBytes, freeBytes = stat.availableBytes)
            }.getOrNull()?.let { add(VolumeSpace(VolumeKind.SdCard, it)) }
        }
    }

    /**
     * True while Android still lets Mimir read [treeUri]. Android drops these grants when the app
     * is uninstalled, so a folder saved before a reinstall can no longer be opened.
     */
    fun hasFolderAccess(treeUri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri == treeUri }

    fun storageInfo(rootUri: Uri): StorageInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val storageManager = context.getSystemService(StorageManager::class.java)
            val directory = storageManager?.getStorageVolume(rootUri)?.directory ?: return null
            val stat = StatFs(directory.path)
            StorageInfo(totalBytes = stat.totalBytes, freeBytes = stat.availableBytes)
        }.getOrNull()
    }

    /** Space on the device's shared storage, for the header readout before any folder is picked. */
    fun primaryStorageInfo(): StorageInfo? = runCatching {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        StorageInfo(totalBytes = stat.totalBytes, freeBytes = stat.availableBytes)
    }.getOrNull()

    fun loadVitaShortcutCatalog(): List<VitaApp> =
        context.assets.open("vita_shortcuts.tsv").bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val parts = line.split('\t', limit = 2)
                if (parts.size != 2) return@mapNotNull null
                val title = parts[0].trim()
                val appId = parts[1].trim()
                if (title.isEmpty() || appId.isEmpty()) return@mapNotNull null
                VitaApp(
                    titleId = appId,
                    title = title,
                    sourcePath = "shortcut-db",
                )
            }.toList()
        }

    fun scanTree(
        rootUri: Uri,
        scanHiddenFolders: Boolean = false,
        onFileScanned: ((Int) -> Unit)? = null,
        shouldStop: (() -> Boolean)? = null,
    ): List<RomEntry> {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return emptyList()
        return buildList {
            walk(
                treeUri = root.uri,
                documentId = DocumentsContract.getDocumentId(root.uri),
                sourceSegments = emptyList(),
                outputSegments = emptyList(),
                collector = this,
                scanHiddenFolders = scanHiddenFolders,
                counter = FileCounter(onFileScanned),
                shouldStop = shouldStop,
            )
        }
    }

    /** Text of a small file such as a CUE sheet, or null when it is missing, unreadable or too big to be one. */
    fun readSmallTextFile(rootUri: Uri, relativePath: String): String? = runCatching {
        val file = DocumentFile.fromTreeUri(context, rootUri)?.findRelative(relativePath)?.takeIf { it.length() <= MAX_TEXT_BYTES }
        file?.let { context.contentResolver.openInputStream(it.uri)?.use { input -> TextFiles.decode(input.readBytes()) } }
    }.getOrNull()

    /**
     * Scans compatible files in the selected root and system-specific child folders only.
     * This keeps, for example, a Dreamcast scan from picking up PS1 cue sheets elsewhere in a ROM root.
     * Folder names are matched loosely, so "dc", "Dreamcast" and "Sega - Dreamcast" all count.
     */
    fun scanChdTree(
        rootUri: Uri,
        folderAliases: Set<String>,
        supportedExtensions: Set<String>,
        outputExtension: String = "chd",
        onFileScanned: ((Int) -> Unit)? = null,
        shouldStop: (() -> Boolean)? = null,
    ): List<RomEntry> {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return emptyList()
        val rootId = DocumentsContract.getDocumentId(root.uri)
        return scanSystemFolders(
            treeUri = root.uri,
            rootName = root.name.orEmpty(),
            rootChildren = listChildren(root.uri, rootId),
            folderAliases = folderAliases,
            // Existing outputs are included so the planner can mark their matching source image as an
            // overwrite choice. The planner itself only creates operations for supported source types.
            scanExtensions = supportedExtensions + outputExtension,
            includeLooseFiles = true,
            counter = FileCounter(onFileScanned),
            shouldStop = shouldStop,
        )
    }

    /**
     * Scans every CHD system's folders, keyed by system. The ROM root is listed once and shared by
     * every system, since an ES-DE root holds well over a hundred folders. Files loose in the root
     * count only when the root is itself a system folder, since an .iso alone can't say which
     * console it is for. A folder with no system folders at all is scanned by file type instead.
     */
    fun scanChdSystems(
        rootUri: Uri,
        onFileScanned: ((Int) -> Unit)? = null,
        shouldStop: (() -> Boolean)? = null,
    ): Map<ChdSystem, List<RomEntry>> {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return emptyMap()
        val rootName = root.name.orEmpty()
        val rootChildren = listChildren(root.uri, DocumentsContract.getDocumentId(root.uri))
        // One counter for every system, so the label keeps counting up rather than restarting.
        val counter = FileCounter(onFileScanned)
        val hasSystemFolder = ChdSystem.entries.any { system ->
            SystemFolders.matches(rootName, system.folderAliases) ||
                rootChildren.any { it.isDirectory && SystemFolders.matches(it.name, system.folderAliases) }
        }
        if (!hasSystemFolder) {
            return scanImagesBySignature(root.uri, DocumentsContract.getDocumentId(root.uri), counter, shouldStop)
        }
        return ChdSystem.entries.associateWith { system ->
            scanSystemFolders(
                treeUri = root.uri,
                rootName = rootName,
                rootChildren = rootChildren,
                folderAliases = system.folderAliases,
                scanExtensions = system.supportedExtensions + system.unconvertibleExtensions + "chd",
                includeLooseFiles = false,
                counter = counter,
                shouldStop = shouldStop,
            )
        }.filterValues { it.isNotEmpty() }
    }

    /**
     * Used when the picked folder isn't a ROM root, such as a folder of Dreamcast games or a single
     * game's folder. With no system folder to go by, a file counts only when its extension belongs
     * to one system, as a .gdi belongs to the Dreamcast. A .cue or .iso could be for any of several
     * consoles, so those still need a system folder.
     */
    private fun scanImagesBySignature(
        treeUri: Uri,
        rootDocumentId: String,
        counter: FileCounter,
        shouldStop: (() -> Boolean)?,
    ): Map<ChdSystem, List<RomEntry>> {
        val found = buildList {
            walkChdDirectory(
                treeUri = treeUri,
                documentId = rootDocumentId,
                sourceSegments = emptyList(),
                outputSegments = emptyList(),
                supportedExtensions = ChdPlanner.extensionsWithOneSystem.keys + "chd",
                collector = this,
                counter = counter,
                shouldStop = shouldStop,
                skipHiddenAndUnreadable = true,
            )
        }
        return ChdPlanner.groupBySignature(found)
    }

    private fun scanSystemFolders(
        treeUri: Uri,
        rootName: String,
        rootChildren: List<TreeNode>,
        folderAliases: Set<String>,
        scanExtensions: Set<String>,
        /** False when several systems share one scan, so a loose file isn't claimed by all of them. */
        includeLooseFiles: Boolean,
        counter: FileCounter,
        shouldStop: (() -> Boolean)?,
    ): List<RomEntry> {
        // When the picked folder is itself the system folder, such as "Nintendo 3DS", scan all of it.
        val rootIsSystemFolder = SystemFolders.matches(rootName, folderAliases)
        val scanLooseFiles = includeLooseFiles || rootIsSystemFolder
        return buildList {
            rootChildren.forEach { child ->
                if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
                when {
                    child.isFile && scanLooseFiles -> {
                        counter.fileChecked()
                        if (child.extension in scanExtensions) {
                            addChdEntry(treeUri, child, rootChildren, emptyList(), emptyList(), this)
                        }
                    }

                    child.isDirectory && (rootIsSystemFolder || SystemFolders.matches(child.name, folderAliases)) -> {
                        walkChdDirectory(
                            treeUri = treeUri,
                            documentId = child.documentId,
                            sourceSegments = listOf(child.name),
                            outputSegments = listOf(child.name),
                            supportedExtensions = scanExtensions,
                            collector = this,
                            counter = counter,
                            shouldStop = shouldStop,
                        )
                    }
                }
            }
        }
    }

    /** Keeps the Xbox disc images that still carry a Redump video partition. */
    fun filterXboxImagesNeedingXiso(
        rootUri: Uri,
        entries: List<RomEntry>,
        shouldStop: (() -> Boolean)? = null,
    ): List<RomEntry> {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return emptyList()
        val xisoRunner = XisoRunner(context)
        return entries.filter { entry ->
            if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
            if (!entry.fileName.endsWith(".iso", ignoreCase = true)) return@filter true
            val file = root.findRelative(entry.relativePath) ?: return@filter false
            val offset = xisoRunner.partitionOffset(file)
            offset != null && offset != 0L
        }
    }

    /**
     * Reads each .3ds/.cci header and sorts out the ROMs Azahar can't compress. Other files, such as
     * existing .zcci outputs, are kept so the planner can still spot overwrites.
     */
    fun splitAzaharImages(
        rootUri: Uri,
        entries: List<RomEntry>,
        shouldStop: (() -> Boolean)? = null,
    ): AzaharScan {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return AzaharScan(emptyList(), 0, 0)
        var encrypted = 0
        var alreadyCompressed = 0
        val kept = entries.filter { entry ->
            if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
            val extension = entry.fileName.substringAfterLast('.', "").lowercase()
            if (extension !in ConverterTool.AzaharZcci.sourceExtensions) return@filter true
            val file = root.findRelative(entry.relativePath) ?: return@filter false
            // An unreadable header is left for Azahar to judge, so it can report its own error.
            val state = runCatching { context.withImageReader(file.uri, ThreeDsRom::inspect) }.getOrNull()
            when (state) {
                ThreeDsRomState.Encrypted -> encrypted++
                ThreeDsRomState.AlreadyCompressed -> alreadyCompressed++
                else -> Unit
            }
            state != ThreeDsRomState.Encrypted && state != ThreeDsRomState.AlreadyCompressed
        }
        return AzaharScan(kept, encrypted, alreadyCompressed)
    }

    /** The ROMs worth sending to Azahar, and how many were left out and why. */
    data class AzaharScan(
        val entries: List<RomEntry>,
        val encryptedCount: Int,
        val alreadyCompressedCount: Int,
    )

    fun loadExistingVitaShortcuts(
        rootUri: Uri,
        format: VitaShortcutFormat,
    ): Map<String, String> {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return emptyMap()
        val entries = buildList {
            walk(
                treeUri = root.uri,
                documentId = DocumentsContract.getDocumentId(root.uri),
                sourceSegments = emptyList(),
                outputSegments = emptyList(),
                collector = this,
            )
        }
        return entries
            .filter { it.fileName.endsWith(".${format.extension}", ignoreCase = true) }
            .mapNotNull { entry ->
                val file = root.findRelative(entry.relativePath) ?: return@mapNotNull null
                val appId = runCatching {
                    context.contentResolver.openInputStream(file.uri).use { input ->
                        requireNotNull(input) { "Unable to read ${entry.relativePath}" }
                        input.readBytes().toString(Charsets.UTF_8).trim()
                    }
                }.getOrNull()
                val titleId = appId?.let { contents ->
                    when (format) {
                        VitaShortcutFormat.Psvita -> contents
                        VitaShortcutFormat.Dpt -> contents
                            .lineSequence()
                            .map(String::trim)
                            .dropWhile(String::isBlank)
                            .takeIf { it.firstOrNull() == "[vita_game_id]" }
                            ?.drop(1)
                            ?.firstOrNull { it.isNotBlank() }
                    }
                }
                if (titleId.isNullOrBlank()) null else titleId to entry.relativePath
            }
            .toMap()
    }

    fun scanVitaApps(rootUri: Uri): List<VitaApp> {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return emptyList()
        val appFolder = findVitaAppFolder(root) ?: root
        return appFolder.listFiles()
            .filter { it.isDirectory }
            .mapNotNull { appDirectory ->
                val titleId = appDirectory.name ?: return@mapNotNull null
                val title = readVitaTitle(appDirectory) ?: titleId
                VitaApp(
                    titleId = titleId,
                    title = title,
                    sourcePath = "app/$titleId",
                )
            }
            .sortedWith(compareBy(VitaApp::title, VitaApp::titleId))
    }

    fun hasVita3kInstall(rootUri: Uri): Boolean {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return false
        return findVitaAppFolder(root) != null
    }

    private fun findVitaAppFolder(root: DocumentFile): DocumentFile? {
        if (root.name?.lowercase() == "app" && root.parentFile?.name?.lowercase() == "ux0") {
            return root
        }

        val pathSegments = listOf("Android", "data", "org.vita3k.emulator", "files", "vita", "ux0", "app")
        return findDirectoryAtPath(root, pathSegments)
    }

    private fun findDirectoryAtPath(root: DocumentFile, segments: List<String>): DocumentFile? {
        var current: DocumentFile? = root
        for (segment in segments) {
            current = current?.findFile(segment) ?: return null
            if (!current.isDirectory) return null
        }
        return current
    }

    private fun readVitaTitle(appDirectory: DocumentFile): String? {
        val sceSys = appDirectory.findFile("sce_sys") ?: return null
        val paramSfo = sceSys.findFile("param.sfo") ?: return null
        return runCatching {
            context.contentResolver.openInputStream(paramSfo.uri).use { input ->
                requireNotNull(input) { "Unable to read ${paramSfo.uri}" }
                val metadata = ParamSfoParser.parse(input.readBytes())
                metadata["TITLE"] as? String
            }
        }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    /**
     * One file or folder, with everything a scan needs. A whole folder's worth of these comes back
     * from a single storage query, see [listChildren].
     */
    private data class TreeNode(
        val documentId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
    ) {
        val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
        val isFile: Boolean get() = !isDirectory && mimeType.isNotEmpty()
        val extension: String get() = name.substringAfterLast('.', "").lowercase()
    }

    /** Counts every file a scan looks at, so the progress label moves even before games are found. */
    private class FileCounter(private val onFileScanned: ((Int) -> Unit)?) {
        private var checked = 0

        fun fileChecked() {
            checked++
            onFileScanned?.invoke(checked)
        }
    }

    /**
     * Lists a folder's children, sorted by name, with one query to Android's storage service.
     *
     * DocumentFile makes a separate query every time a name, type or size is read, and sorting by
     * name reads the name again on every comparison. On an SD card each query is slow, so a folder
     * of a few hundred files cost thousands of round trips. Asking for all four columns at once
     * costs one.
     */
    private fun listChildren(treeUri: Uri, parentDocumentId: String): List<TreeNode> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val children = context.contentResolver.query(childrenUri, CHILD_COLUMNS, null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            buildList {
                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(idColumn) ?: continue
                    val name = cursor.getString(nameColumn) ?: continue
                    add(
                        TreeNode(
                            documentId = documentId,
                            name = name,
                            mimeType = cursor.getString(mimeColumn).orEmpty(),
                            sizeBytes = if (cursor.isNull(sizeColumn)) 0L else cursor.getLong(sizeColumn),
                        ),
                    )
                }
            }
        }.orEmpty()
        // Names are already in memory, so sorting no longer touches storage.
        return children.sortedBy { it.name.lowercase() }
    }

    private fun walk(
        treeUri: Uri,
        documentId: String,
        sourceSegments: List<String>,
        outputSegments: List<String>,
        collector: MutableList<RomEntry>,
        scanHiddenFolders: Boolean = false,
        counter: FileCounter = FileCounter(null),
        shouldStop: (() -> Boolean)? = null,
    ) {
        if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
        listChildren(treeUri, documentId).forEach { child ->
            if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
            val childName = child.name
            if (child.isDirectory) {
                if (childName.endsWith(".m3u", ignoreCase = true)) return@forEach
                if (childName.startsWith(".") && !scanHiddenFolders) return@forEach
                walk(
                    treeUri = treeUri,
                    documentId = child.documentId,
                    sourceSegments = sourceSegments + childName,
                    outputSegments = if (childName.startsWith(".")) outputSegments else outputSegments + childName,
                    collector = collector,
                    scanHiddenFolders = scanHiddenFolders,
                    counter = counter,
                    shouldStop = shouldStop,
                )
            } else if (child.isFile) {
                collector += RomEntry(
                    relativePath = (outputSegments + childName).joinToString("/"),
                    fileName = childName,
                    sourcePath = (sourceSegments + childName).joinToString("/"),
                    sizeBytes = child.sizeBytes,
                )
                counter.fileChecked()
            }
        }
    }

    private fun walkChdDirectory(
        treeUri: Uri,
        documentId: String,
        sourceSegments: List<String>,
        outputSegments: List<String>,
        supportedExtensions: Set<String>,
        collector: MutableList<RomEntry>,
        counter: FileCounter,
        shouldStop: (() -> Boolean)? = null,
        /**
         * True when walking a whole picked folder rather than a system folder. Hidden folders are
         * skipped, as other scans do, and a subfolder Android won't list, such as an SD card's
         * "System Volume Information", is passed over instead of failing the whole scan.
         */
        skipHiddenAndUnreadable: Boolean = false,
    ) {
        if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
        val isSubfolder = sourceSegments.isNotEmpty()
        val children = if (skipHiddenAndUnreadable && isSubfolder) {
            try {
                listChildren(treeUri, documentId)
            } catch (error: SecurityException) {
                emptyList()
            } catch (error: IllegalArgumentException) {
                // Android's storage provider reports an unreadable folder this way too.
                emptyList()
            }
        } else {
            listChildren(treeUri, documentId)
        }
        children.forEach { child ->
            if (shouldStop?.invoke() == true) throw OperationStoppedException("Scan stopped by user.")
            when {
                child.isDirectory && skipHiddenAndUnreadable && child.name.startsWith(".") -> Unit

                child.isDirectory -> walkChdDirectory(
                    treeUri = treeUri,
                    documentId = child.documentId,
                    sourceSegments = sourceSegments + child.name,
                    outputSegments = outputSegments + child.name,
                    supportedExtensions = supportedExtensions,
                    collector = collector,
                    counter = counter,
                    shouldStop = shouldStop,
                    skipHiddenAndUnreadable = skipHiddenAndUnreadable,
                )

                child.isFile -> {
                    counter.fileChecked()
                    if (child.extension in supportedExtensions) {
                        addChdEntry(treeUri, child, children, sourceSegments, outputSegments, collector)
                    }
                }
            }
        }
    }

    private fun addChdEntry(
        treeUri: Uri,
        child: TreeNode,
        siblings: List<TreeNode>,
        sourceSegments: List<String>,
        outputSegments: List<String>,
        collector: MutableList<RomEntry>,
    ) {
        collector += RomEntry(
            relativePath = (outputSegments + child.name).joinToString("/"),
            fileName = child.name,
            sourcePath = (sourceSegments + child.name).joinToString("/"),
            sizeBytes = chdInputSize(treeUri, child, siblings),
        )
    }

    /** A .cue's size is the size of the tracks it lists, found among the files beside it. */
    private fun chdInputSize(treeUri: Uri, source: TreeNode, siblings: List<TreeNode>): Long {
        if (source.extension != "cue") return source.sizeBytes
        val cueUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, source.documentId)
        val cueContents = context.contentResolver.openInputStream(cueUri)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: return 0L
        val sizesByName = siblings.associate { it.name to it.sizeBytes }
        return CUE_FILE_PATTERN.findAll(cueContents)
            .map { it.groupValues[1] }
            .distinct()
            .sumOf { fileName -> sizesByName[fileName] ?: 0L }
    }

    private companion object {
        const val MAX_TEXT_BYTES = 4L * 1024 * 1024
        val CHILD_COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val CUE_FILE_PATTERN = Regex("""(?im)^\s*FILE\s+\"([^\"]+)\"""")
    }
}
