package pup.app.mimir.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import pup.app.mimir.domain.*
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

internal data class LibraryScan(val games: List<LibraryGame>, val files: Map<String, Uri>, val stamps: Map<String, Pair<Long, Long>>, val references: Map<String, String>)
internal data class StoredDat(val file: String, val catalogue: DatCatalogue)

internal class LibraryRepository(private val context: Context) {
    private val cache = FingerprintCache(context)
    private val datDirectory = File(context.filesDir, "dats").apply { mkdirs() }
    fun catalogues(): List<StoredDat> = datDirectory.listFiles().orEmpty().filter { it.extension == "dat" }.mapNotNull { file ->
        runCatching { StoredDat(file.name, file.inputStream().use { DatXml.read(it, File(datDirectory, "${file.nameWithoutExtension}.source").takeIf { it.isFile }?.readText() ?: file.nameWithoutExtension) }) }.getOrNull()
    }
    fun importDat(uri: Uri) {
        val label = DocumentFile.fromSingleUri(context, uri)?.name ?: "Imported DAT"
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            if (label.endsWith(".zip", true)) {
                ZipInputStream(input.buffered()).use { zip ->
                    var count = 0
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && entry.name.substringAfterLast('.').lowercase() in setOf("dat", "xml")) {
                            saveDat(readLimited(zip), "$label / ${entry.name}"); count++
                        }
                        zip.closeEntry()
                    }
                    require(count > 0) { "No XML DAT files found in the ZIP." }
                }
            } else saveDat(readLimited(input), label)
        }
    }
    /** Returns true when an existing DAT with the same provider and system was replaced. */
    fun saveDat(bytes: ByteArray, source: String): Boolean {
        val parsed = bytes.inputStream().use { DatXml.read(it, source) }
        val provider = DatStorageKey.provider(bytes, source)
        val stem = DatStorageKey.stem(provider, parsed.system)
        val temp = File(datDirectory, "${UUID.randomUUID()}.tmp")
        try {
            temp.writeBytes(bytes)
            val target = File(datDirectory, "$stem.dat")
            val replaced = target.isFile
            require(temp.renameTo(target)) { "Unable to save DAT." }
            File(datDirectory, "$stem.source").writeText(source)
            removeLegacyCopy(parsed.system, provider)
            return replaced
        } finally { temp.delete() }
    }
    /**
     * Copies every .dat, .xml and .zip found in a folder (and its subfolders) into the app. One bad file never stops the rest:
     * it is counted as rejected. Only Stop cancels the import.
     */
    fun importDatFolder(treeUri: Uri, checkActive: () -> Unit): DatImportResult {
        val files = linkedMapOf<String, ListedFile>()
        listFolder(treeUri, DocumentsContract.getTreeDocumentId(treeUri), "", files, checkActive)
        var total = DatImportResult()
        files.values.filter { it.name.substringAfterLast('.').lowercase() in setOf("dat", "xml", "zip") }.forEach { file ->
            checkActive()
            total += importOne(file, checkActive)
        }
        return total
    }
    private fun importOne(file: ListedFile, checkActive: () -> Unit): DatImportResult {
        var result = DatImportResult()
        fun save(bytes: ByteArray, source: String) {
            result += runCatching { saveDat(bytes, source) }.fold({ if (it) DatImportResult(replaced = 1) else DatImportResult(added = 1) }, { DatImportResult(rejected = 1) })
        }
        val opened = runCatching {
            requireNotNull(context.contentResolver.openInputStream(file.uri)).use { input ->
                if (file.name.endsWith(".zip", true)) {
                    ZipInputStream(input.buffered()).use { zip ->
                        var found = false
                        while (true) {
                            checkActive()
                            val entry = zip.nextEntry ?: break
                            if (!entry.isDirectory && entry.name.substringAfterLast('.').lowercase() in setOf("dat", "xml")) {
                                found = true
                                val bytes = runCatching { readLimited(zip) }.getOrNull()
                                if (bytes == null) result += DatImportResult(rejected = 1) else save(bytes, "${file.name} / ${entry.name}")
                            }
                            zip.closeEntry()
                        }
                        if (!found) result += DatImportResult(rejected = 1)
                    }
                } else save(readLimited(input), file.name)
            }
        }
        // Stop must not be swallowed as a rejected file.
        checkActive()
        if (opened.isFailure) result += DatImportResult(rejected = 1)
        return result
    }
    /** Older versions stored DATs as "<system>.dat". Drop that copy once a DAT from the same provider replaces it. */
    private fun removeLegacyCopy(system: String, provider: String) {
        val legacy = DatStorageKey.legacyStem(system)
        val file = File(datDirectory, "$legacy.dat").takeIf { it.isFile } ?: return
        val source = File(datDirectory, "$legacy.source").takeIf { it.isFile }?.readText().orEmpty()
        val head = file.inputStream().use { it.readNBytes(4096) }
        if (DatStorageKey.provider(head, source) == provider) {
            file.delete(); File(datDirectory, "$legacy.source").delete()
        }
    }
    /** Opens a Redump URL and follows redirects by hand, so every hop is checked against [RedumpUrlPolicy]. */
    private fun openRedump(start: java.net.URL): java.net.HttpURLConnection {
        var current = start
        repeat(RedumpUrlPolicy.MAX_REDIRECTS + 1) {
            require(RedumpUrlPolicy.isAllowed(current)) { "Use an official Redump DAT download link." }
            val connection = current.openConnection() as java.net.HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000; connection.readTimeout = 30000
            if (connection.responseCode !in setOf(301, 302, 303, 307, 308)) return connection
            val next = RedumpUrlPolicy.redirectTarget(current, connection.getHeaderField("Location"))
            connection.disconnect()
            current = requireNotNull(next) { "Redump redirected somewhere that is not an official download link." }
        }
        error("Redump redirected too many times.")
    }
    fun downloadDat(url: String) {
        val parsed = java.net.URL(url)
        require(RedumpUrlPolicy.isAllowed(parsed)) { "Use an official Redump DAT download link." }
        val connection = openRedump(parsed)
        try {
            require(connection.responseCode in 200..299) { "DAT download failed: HTTP ${connection.responseCode}" }
            val bytes = connection.inputStream.use(::readLimited)
            if (bytes.size >= 2 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()) {
                ZipInputStream(bytes.inputStream()).use { zip ->
                    var imported = 0
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && entry.name.substringAfterLast('.').lowercase() in setOf("dat", "xml")) { saveDat(readLimited(zip), url); imported++ }
                        zip.closeEntry()
                    }
                    require(imported > 0) { "The download contains no XML DAT files." }
                }
            } else saveDat(bytes, url)
        } finally { connection.disconnect() }
    }
    fun downloadSources(): List<Pair<String, String>> {
        val connection = openRedump(java.net.URL("https://redump.info/downloads"))
        try {
            require(connection.responseCode in 200..299) { "Unable to load Redump systems." }
            val html = connection.inputStream.use { String(readLimited(it), Charsets.UTF_8) }
            return Regex("(?is)<tr[^>]*>(.*?)</tr>").findAll(html).mapNotNull { row ->
                val cells = Regex("(?is)<td[^>]*>(.*?)</td>").findAll(row.value).toList()
                val name = cells.firstOrNull()?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim() ?: return@mapNotNull null
                val link = Regex("(?i)href=[\"']([^\"']*/datfile/[^\"']+)[\"']").find(row.value)?.groupValues?.get(1) ?: return@mapNotNull null
                name to java.net.URL(java.net.URL("https://redump.info"), link).toString()
            }.toList().also { require(it.isNotEmpty()) { "The source listing changed. Open the source page and import a DAT instead." } }
        } finally { connection.disconnect() }
    }
    fun removeDat(file: String) {
        require(File(file).name == file) { "Invalid DAT filename." }
        require(File(datDirectory, file).delete()) { "Unable to remove DAT." }
        File(datDirectory, "${file.substringBeforeLast('.')}.source").delete()
    }
    fun persistFolder(uri: Uri) = context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    private fun readLimited(input: InputStream): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= 64 * 1024 * 1024) { "This DAT exceeds the 64 MiB import limit." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
    /** One file as the folder listing reported it: no further storage queries were needed to learn this. */
    internal data class ListedFile(val path: String, val uri: Uri, val name: String, val size: Long, val modified: Long)

    /**
     * Lists a folder with a single query that returns every child's name, type, size and date.
     * DocumentFile asks the storage provider again for each of those on each file, which on a big
     * library or an SD card meant tens of thousands of slow round trips before any hashing started.
     */
    private fun listFolder(treeUri: Uri, folderId: String, prefix: String, files: MutableMap<String, ListedFile>, checkActive: () -> Unit) {
        checkActive()
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        class Child(val id: String, val name: String, val mime: String, val size: Long, val modified: Long)
        val children = context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId), columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    add(Child(id, name, cursor.getString(2).orEmpty(), if (cursor.isNull(3)) 0L else cursor.getLong(3), if (cursor.isNull(4)) 0L else cursor.getLong(4)))
                }
            }
        }.orEmpty().sortedBy { it.name }
        children.forEach { child ->
            checkActive()
            if (child.name.startsWith('.')) return@forEach
            val path = RelativePaths.join(prefix, child.name)
            if (child.mime == DocumentsContract.Document.MIME_TYPE_DIR) listFolder(treeUri, child.id, path, files, checkActive)
            else files[path] = ListedFile(path, DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id), child.name, child.size, child.modified)
        }
    }
    /** Current size and modified time in one query, or null if the file is gone. */
    internal fun liveStamp(uri: Uri): Pair<Long, Long>? = runCatching {
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) (if (cursor.isNull(0)) 0L else cursor.getLong(0)) to (if (cursor.isNull(1)) 0L else cursor.getLong(1)) else null
        }
    }.getOrNull()

    fun scan(rootUri: Uri, deep: Boolean, force: Boolean = false, checkActive: () -> Unit, progress: (String) -> Unit, counts: (done: Int, total: Int) -> Unit = { _, _ -> }): LibraryScan {
        val rootId = if (DocumentsContract.isDocumentUri(context, rootUri)) DocumentsContract.getDocumentId(rootUri) else DocumentsContract.getTreeDocumentId(rootUri)
        val files = linkedMapOf<String, ListedFile>()
        listFolder(rootUri, rootId, "", files, checkActive)
        val references = files.filterKeys { it.substringAfterLast('.').lowercase() in setOf("cue", "gdi", "m3u") }
            .mapValues { (_, file) -> requireNotNull(context.contentResolver.openInputStream(file.uri)).use { String(readLimited(it), Charsets.UTF_8) } }
        val descriptorTracks = references.filterKeys { !it.endsWith(".m3u", true) }.mapValues { (path, text) ->
            trackNames(path, text).map { name -> resolve(RelativePaths.parentOf(path), name) }
        }
        val claimed = descriptorTracks.values.flatten().toSet()
        val games = mutableListOf<LibraryGame>()
        val total = files.size - files.keys.count { it in claimed }
        var done = 0
        counts(0, total)
        files.forEach { (path, file) ->
            checkActive()
            if (path in claimed) return@forEach
            progress(path)
            counts(++done, total)
            val extension = path.substringAfterLast('.').lowercase()
            if (extension in setOf("m3u", "txt", "xml", "dat", "png", "jpg", "sbi", "dkey", "dpt", "psvita")) return@forEach
            val tracks = descriptorTracks[path]
            val paths = if (tracks != null) listOf(path) + tracks else listOf(path)
            val scanStamp = file.size to file.modified
            // Only files whose bytes were read need re-checking: a cached answer cannot be half-read.
            var read = false
            val onRead = { read = true }
            fun ensureUnchanged(message: String) { if (read) require(liveStamp(file.uri) == scanStamp) { message } }
            val game = try {
                val result = when {
                    extension in setOf("chd", "rvz") -> if (deep) {
                        val contents = if (force) null else cache.read(file.uri, file.size, file.modified, "deep:$extension")
                        val verified = contents ?: DeepDiscScanner(context).scan(requireNotNull(DocumentFile.fromSingleUri(context, file.uri)), extension, rootUri, checkActive, progress).also {
                            read = true
                            ensureUnchanged("File changed during deep scan. Scan again.")
                            cache.write(file.uri, file.size, file.modified, "deep:$extension", it)
                        }
                        LibraryGame(path, listOf(path), verified)
                    } else LibraryGame(path, listOf(path), emptyList(), warning = "Enable deep scan to verify compressed discs")
                    tracks != null -> {
                        require(tracks.isNotEmpty() && tracks.distinct().size == tracks.size) { "No independent track files found" }
                        val hashes = tracks.map { track -> LibraryContent(track, fingerprint(requireNotNull(files[track]) { "Missing track: $track" }, checkActive, force)) }
                        LibraryGame(path, paths, hashes, references[path])
                    }
                    extension == "zip" || extension == "7z" -> {
                        val kind = if (extension == "zip") "zip-disc-v2" else "sevenz-disc-v1"
                        val cached = if (force) null else cache.read(file.uri, file.size, file.modified, kind)
                        val contents = cached?.toMutableList() ?: mutableListOf()
                        val descriptors = linkedMapOf<String, String>()
                        if (cached == null) {
                            read = true
                            forEachArchiveEntry(file.uri, extension, checkActive) { name, data ->
                                when (name.substringAfterLast('.').lowercase()) {
                                    "cue", "gdi" -> descriptors[name] = String(readLimited(data), Charsets.UTF_8)
                                    "m3u" -> Unit
                                    else -> contents += LibraryContent(name, RomFingerprint.read(data, checkActive))
                                }
                            }
                        }
                        if (descriptors.isNotEmpty()) {
                            require(descriptors.size == 1) { "ZIP contains multiple disc descriptors. Scan separate disc sets." }
                            val (descriptorPath, text) = descriptors.entries.single()
                            val tracks = trackNames(descriptorPath, text).map { resolve(RelativePaths.parentOf(descriptorPath), it) }
                            val ordered = tracks.map { track -> requireNotNull(contents.find { it.path == track }) { "Missing archived track: $track" } }
                            require(ordered.size == contents.size && tracks.distinct().size == tracks.size) { "ZIP contains files outside the disc set." }
                            contents.clear(); contents.addAll(ordered)
                        }
                        if (cached == null) {
                            ensureUnchanged("Archive changed during scan. Scan again.")
                            cache.write(file.uri, file.size, file.modified, kind, contents)
                        }
                        LibraryGame(path, listOf(path), contents)
                    }
                    extension in RAW_EXTENSIONS -> LibraryGame(path, listOf(path), listOf(LibraryContent(path, fingerprint(file, checkActive, force, onRead))))
                    else -> LibraryGame(path, listOf(path), emptyList(), warning = "Unsupported format: .$extension")
                }
                ensureUnchanged("File changed during scan. Scan again.")
                result
            } catch (error: Exception) {
                checkActive()
                LibraryGame(path, paths, emptyList(), warning = error.message ?: "Unable to read content")
            }
            games += game
        }
        counts(total, total)
        return LibraryScan(games, files.mapValues { it.value.uri }, files.mapValues { it.value.size to it.value.modified }, references)
    }
    /** Reads each file inside a ZIP or 7z archive in turn. [block] must consume its stream before returning. */
    private fun forEachArchiveEntry(uri: Uri, extension: String, checkActive: () -> Unit, block: (name: String, data: InputStream) -> Unit) {
        if (extension == "zip") {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input -> ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    checkActive()
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) block(entry.name, zip)
                    zip.closeEntry()
                }
            } }
            return
        }
        // 7z keeps its index at the end of the file, so it needs random access rather than a stream.
        val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(uri, "r")) { "Unable to read archive." }
        descriptor.use {
            java.io.FileInputStream(it.fileDescriptor).channel.use { channel -> SevenZipReader.forEachEntry(channel, checkActive, block) }
        }
    }
    internal fun fingerprint(file: ListedFile, checkActive: () -> Unit, force: Boolean = false, onRead: () -> Unit = {}): RomFingerprint {
        checkActive()
        if (!force) cache.read(file.uri, file.size, file.modified, "raw")?.singleOrNull()?.let { return it.hash }
        onRead()
        val hash = requireNotNull(context.contentResolver.openInputStream(file.uri)).use { RomFingerprint.read(it, checkActive) }
        require(liveStamp(file.uri) == file.size to file.modified) { "File changed during hashing. Scan again." }
        cache.write(file.uri, file.size, file.modified, "raw", listOf(LibraryContent("", hash)))
        return hash
    }

    fun applyRenames(rootUri: Uri, scan: LibraryScan, changes: List<LibraryRename>, checkActive: () -> Unit): Int {
        val root = requireNotNull(DocumentFile.fromTreeUri(context, rootUri))
        val moves = linkedMapOf<String, String>()
        changes.forEach { change -> change.moves.forEach { (source, target) ->
            require(source !in moves || moves[source] == target) { "Shared track has conflicting targets: $source" }
            moves[source] = target
        } }
        require(moves.isNotEmpty()) { "No changes selected." }
        require(moves.values.map(String::lowercase).distinct().size == moves.size) { "Two files would use the same target." }
        moves.forEach { (source, target) ->
            require(scan.files.keys.none { it.equals(target, true) && it != source }) { "Target already exists: $target" }
            require(!source.equals(target, true)) { "Case-only renames are not supported by this storage provider." }
            checkStamp(scan, source)
        }
        // Do not move files shared with an unselected descriptor.
        val selectedPrimaries = changes.map { it.primary }.toSet()
        scan.references.filterKeys { it !in selectedPrimaries && it !in moves && !it.endsWith(".m3u", true) }.forEach { (path, text) ->
            require(trackNames(path, text).none { resolve(RelativePaths.parentOf(path), it) in moves }) { "A track is shared by an unselected descriptor: $path" }
        }
        val rewrites = scan.references.mapValues { (path, text) -> LibraryNaming.rewriteReferences(path, text, moves) }
            .filter { (path, text) -> text != scan.references[path] && path !in moves }
        rewrites.keys.forEach { checkStamp(scan, it) }
        // A same-folder rename is instant, atomic and keeps the file's bytes, so it needs no copy and
        // no verification. Everything else (other folders, playlists whose text changes, providers
        // without rename support) is copied and verified, then the original is removed.
        val renames = moves.filter { (source, target) ->
            scan.references[source] == null && RenameStrategy.isSameFolderRename(source, target) && supportsRename(scan.files[source])
        }
        val copies = moves - renames.keys
        StorageGuard(context).requireSpace(rootUri, 0, copies.keys.sumOf { scan.stamps[it]?.first ?: 0L })
        val created = mutableListOf<DocumentFile>()
        val rewritten = mutableListOf<String>()
        val renamed = mutableListOf<Pair<Uri, String>>() // new location and the original name
        val copiedLate = mutableListOf<String>()
        try {
            copies.forEach { (source, target) ->
                checkActive()
                require(root.findRelative(target) == null) { "Target appeared since the scan: $target" }
                val file = create(root, target)
                created += file
                val text = scan.references[source]?.let { LibraryNaming.rewriteReferences(source, it, moves) }
                if (text != null) writeText(file, text)
                else copyVerified(requireNotNull(DocumentFile.fromSingleUri(context, requireNotNull(scan.files[source]))), file, checkActive)
            }
            checkActive()
            // Restore playlist contents if any update fails. Originals are still present at this point.
            rewrites.forEach { (path, text) -> rewritten += path; writeText(requireNotNull(root.findRelative(path)), text) }
            // Renames come last and never check for Stop in between: half a batch renamed would leave
            // playlists pointing at the wrong names. A failure puts every renamed file back.
            renames.forEach { (source, target) ->
                val file = requireNotNull(root.findRelative(source)) { "Missing source: $source" }
                require(root.findRelative(target) == null) { "Target appeared since the scan: $target" }
                val newUri = renameInPlace(file, RelativePaths.nameOf(target))
                if (newUri != null) renamed += newUri to RelativePaths.nameOf(source)
                else {
                    // The provider refused after all: fall back to the verified copy for this file.
                    val copy = create(root, target)
                    created += copy
                    copyVerified(file, copy, checkActive)
                    copiedLate += source
                }
            }
        } catch (error: Exception) {
            renamed.asReversed().forEach { (uri, originalName) -> runCatching { android.provider.DocumentsContract.renameDocument(context.contentResolver, uri, originalName) } }
            rewritten.forEach { path -> runCatching { writeText(requireNotNull(root.findRelative(path)), requireNotNull(scan.references[path])) } }
            created.forEach { it.delete() }
            throw error
        }
        // Every target and reference is committed before any original is removed.
        (copies.keys + copiedLate).forEach { source -> require(root.findRelative(source)?.delete() == true) { "Targets saved, but unable to remove original: $source" } }
        return changes.size
    }
    private fun supportsRename(uri: Uri?): Boolean = uri != null && runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
            cursor.moveToFirst() && cursor.getInt(0) and android.provider.DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0
        }
    }.getOrNull() == true
    /** Renames through the provider and confirms the name stuck. Null means nothing changed; use a copy instead. */
    private fun renameInPlace(file: DocumentFile, newName: String): Uri? {
        val originalName = requireNotNull(file.name)
        val result = runCatching { android.provider.DocumentsContract.renameDocument(context.contentResolver, file.uri, newName) }.getOrNull() ?: return null
        if (DocumentFile.fromSingleUri(context, result)?.name == newName) return result
        // Some providers adjust names they dislike. Put it back rather than leave a surprise.
        val restored = runCatching { android.provider.DocumentsContract.renameDocument(context.contentResolver, result, originalName) }.getOrNull()
        check(restored != null) { "Storage provider changed the file name and it could not be restored: $originalName" }
        return null
    }
    internal fun checkStamp(scan: LibraryScan, path: String) {
        val live = liveStamp(requireNotNull(scan.files[path]) { "Missing source: $path" }) ?: error("File changed since scan: $path. Scan again.")
        val stamp = requireNotNull(scan.stamps[path])
        require(live.first == stamp.first && (stamp.second == 0L || live.second == stamp.second)) { "File changed since scan: $path. Scan again." }
    }
    internal fun copyVerified(source: DocumentFile, target: DocumentFile, checkActive: () -> Unit) {
        val original = requireNotNull(context.contentResolver.openInputStream(source.uri)).use { input ->
            requireNotNull(context.contentResolver.openOutputStream(target.uri, "w")).use { output ->
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(1024 * 1024)
                while (true) { checkActive(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count); digest.update(buffer, 0, count) }
                digest.digest()
            }
        }
        val stamp = liveStamp(target.uri) ?: error("Copy verification failed. Original was kept.")
        val actual = fingerprint(ListedFile("", target.uri, target.name.orEmpty(), stamp.first, stamp.second), checkActive, force = true).sha256
        require(original.joinToString("") { "%02x".format(it) } == actual) { "Copy verification failed. Original was kept." }
    }
    internal fun create(root: DocumentFile, path: String): DocumentFile {
        var folder = root
        val parts = path.split('/')
        require(parts.none { it.isBlank() || it == "." || it == ".." }) { "Unsafe target path." }
        parts.dropLast(1).forEach { part -> folder = folder.findFile(part)?.also { require(it.isDirectory) } ?: requireNotNull(folder.createDirectory(part)) }
        require(folder.findFile(parts.last()) == null) { "Target already exists: $path" }
        return requireNotNull(folder.createFile("application/octet-stream", parts.last())).also { require(it.name == parts.last()) { "Storage provider changed the target name." } }
    }
    private fun writeText(file: DocumentFile, text: String) { requireNotNull(context.contentResolver.openOutputStream(file.uri, "wt")).use { it.write(text.toByteArray()) } }
    companion object {
        internal fun trackNames(path: String, text: String): List<String> = when (path.substringAfterLast('.').lowercase()) {
            "cue" -> Regex("(?im)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))").findAll(text).map { it.groupValues[1].ifBlank { it.groupValues[2] } }.toList()
            "gdi" -> text.lineSequence().drop(1).mapNotNull { Regex("^\\s*\\d+\\s+\\d+\\s+\\d+\\s+\\d+\\s+(?:\"([^\"]+)\"|(\\S+))").find(it)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } } }.toList()
            else -> emptyList()
        }
        internal fun resolve(parent: String, name: String): String {
            require(!name.startsWith('/') && !name.contains('\\') && name.split('/').none { it == ".." }) { "Unsupported track reference: $name" }
            return RelativePaths.join(parent, name)
        }
        val RAW_EXTENSIONS = setOf("gb", "gbc", "gba", "nds", "nes", "fds", "fig", "sfc", "smc", "swc", "n64", "v64", "z64", "a26", "a52", "a78", "lnx", "md", "gen", "smd", "32x", "sms", "gg", "sg", "sc", "pce", "sgx", "ws", "wsc", "ngp", "ngc", "col", "cv", "d64", "tap", "tzx", "z80", "sna", "rom", "mx1", "mx2", "iso", "bin", "3ds", "cci")
    }
}
