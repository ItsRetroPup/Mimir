package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import pup.app.mimir.data.OutputChecks.hex
import pup.app.mimir.domain.FileOperation
import pup.app.mimir.domain.OperationPlan
import pup.app.mimir.domain.RelativePaths
import pup.app.mimir.domain.RomArchiveFormat
import pup.app.mimir.domain.StoragePeak
import pup.app.mimir.domain.StorageStep
import java.io.File
import java.io.OutputStream
import java.security.DigestInputStream

class PlanExecutor(private val context: Context) {
    private val chdmanRunner = ChdmanRunner(context)
    private val nativeConverterRunner = NativeConverterRunner(context)
    private val xisoRunner = XisoRunner(context)
    fun apply(
        rootUri: Uri,
        plan: OperationPlan,
        /** Called after each operation, with the space saved so far and the size of the sources converted so far. */
        onProgress: ((completedOperations: Int, totalOperations: Int, spaceSavedBytes: Long, originalBytes: Long) -> Unit)? = null,
        onCurrentOperationProgress: ((Float) -> Unit)? = null,
        onOperationStarted: ((FileOperation) -> Unit)? = null,
        cancellation: OperationCancellation? = null,
    ): Result<ExecutionResult> = runCatching {
        require(plan.operations.isNotEmpty()) { "No valid changes to apply." }
        val root = DocumentFile.fromTreeUri(context, rootUri)
            ?: error("Unable to access selected ROM folder.")

        preflightStorage(root, plan)
        var spaceSavedBytes = 0L
        var originalBytes = 0L
        plan.operations.forEachIndexed { index, operation ->
            if (cancellation?.shouldStopBeforeNextOperation() == true) {
                return@runCatching ExecutionResult(completedOperations = index, stopped = true, spaceSavedBytes = spaceSavedBytes, originalBytes = originalBytes)
            }
            onOperationStarted?.invoke(operation)
            when (operation) {
                is FileOperation.CreateDirectory -> {
                    if (findDirectory(root, operation.relativePath) == null) {
                        ensureDirectory(root, operation.relativePath)
                    }
                }

                is FileOperation.MoveFile -> {
                    val sourceFile = root.findRelative(operation.sourcePath)
                        ?: error("Missing source file: ${operation.sourcePath}")
                    val target = createFile(root, operation.targetPath)
                    context.contentResolver.openInputStream(sourceFile.uri).use { input ->
                        requireNotNull(input) { "Unable to read ${operation.sourcePath}" }
                        context.contentResolver.openOutputStream(target.uri, "w").use { output ->
                            requireNotNull(output) { "Unable to write ${operation.targetPath}" }
                            input.copyTo(output)
                        }
                    }
                    // Never delete the original unless the whole copy arrived.
                    try { requireComplete(target, sourceFile.length(), operation.targetPath) }
                    catch (error: Exception) { target.delete(); throw error }
                    if (!sourceFile.delete()) {
                        error("Failed to remove original file: ${operation.sourcePath}")
                    }
                }

                is FileOperation.WriteTextFile -> {
                    val target = createFile(root, operation.relativePath)
                    context.contentResolver.openOutputStream(target.uri, "wt").use { output ->
                        requireNotNull(output) { "Unable to write ${operation.relativePath}" }
                        output.write(operation.contents.toByteArray())
                    }
                }

                is FileOperation.ZipFile -> {
                    val sourceFile = root.findRelative(operation.sourcePath)
                        ?: error("Missing source file: ${operation.sourcePath}")
                    val bound = pup.app.mimir.domain.StorageBudget.outputBound(sourceFile.length())
                    StorageGuard(context).requireSpace(root.uri, if (operation.format == RomArchiveFormat.SevenZip) bound else 0, bound)
                    val target = archiveRom(root, sourceFile, operation, cancellation)
                    val sourceBytes = sourceFile.length().coerceAtLeast(0L)
                    originalBytes += sourceBytes
                    spaceSavedBytes += sourceBytes - target.length()
                    if (!sourceFile.delete()) {
                        error("Failed to remove original file: ${operation.sourcePath}")
                    }
                }

                is FileOperation.ConvertToChd -> {
                    val conversion = chdmanRunner.convert(
                        root = root,
                        operation = operation,
                        cancellation = cancellation,
                        onProgress = onCurrentOperationProgress,
                    )
                    try {
                        StorageGuard(context).requireSpace(root.uri, 0, conversion.output.length())
                        val target = createFile(root, operation.targetPath)
                        try {
                            context.contentResolver.openOutputStream(target.uri, "w").use { output ->
                                requireNotNull(output) { "Unable to write ${operation.targetPath}" }
                                writeBack(conversion.output, output, onCurrentOperationProgress)
                            }
                            requireComplete(target, conversion.output.length(), operation.targetPath)
                        } catch (error: Exception) { target.delete(); throw error }
                        val sourceBytesBefore = conversion.originalSourcePaths
                            .filterNot { sourcePath ->
                                operation.sourcePath.endsWith(".cue", ignoreCase = true) &&
                                    sourcePath == operation.sourcePath
                            }
                            .sumOf { sourceSize(root, it) }
                        originalBytes += sourceBytesBefore
                        spaceSavedBytes += sourceBytesBefore - target.length()
                        if (operation.deleteOriginalFiles) {
                            conversion.originalSourcePaths.forEach { sourcePath ->
                                val source = root.findRelative(sourcePath)
                                    ?: error("Missing original source file: $sourcePath")
                                require(source.delete()) { "Failed to delete original source file: $sourcePath" }
                            }
                        }
                    } finally {
                        conversion.output.delete()
                    }
                }

                is FileOperation.ConvertWithTool -> if (operation.tool.replacesSource) {
                    val sourceBytesBefore = sourceSize(root, operation.sourcePath)
                    val outputBytes = xisoRunner.convertInPlace(
                        root = root,
                        operation = operation,
                        cancellation = cancellation,
                        onProgress = onCurrentOperationProgress,
                    )
                    originalBytes += sourceBytesBefore
                    spaceSavedBytes += sourceBytesBefore - outputBytes
                } else {
                    val conversion = nativeConverterRunner.convert(
                        root = root,
                        operation = operation,
                        cancellation = cancellation,
                        onProgress = onCurrentOperationProgress,
                    )
                    try {
                        StorageGuard(context).requireSpace(root.uri, 0, conversion.output.length())
                        val target = createFile(root, operation.targetPath)
                        try {
                            context.contentResolver.openOutputStream(target.uri, "w").use { output ->
                                requireNotNull(output) { "Unable to write ${operation.targetPath}" }
                                writeBack(conversion.output, output, onCurrentOperationProgress)
                            }
                            requireComplete(target, conversion.output.length(), operation.targetPath)
                        } catch (error: Exception) { target.delete(); throw error }
                        val sourceBytes = sourceSize(root, operation.sourcePath)
                        originalBytes += sourceBytes
                        spaceSavedBytes += sourceBytes - target.length()
                        // Only once the output is fully written, so a failed conversion keeps its source.
                        if (operation.deleteOriginalFile) {
                            val source = root.findRelative(operation.sourcePath)
                                ?: error("Missing original source file: ${operation.sourcePath}")
                            require(source.delete()) { "Failed to delete original source file: ${operation.sourcePath}" }
                        }
                    } finally {
                        conversion.output.delete()
                    }
                }

                // The shared planner can set an existing playlist aside when replacing it. Android's
                // organiser never asks for that yet, so fail clearly rather than skip a step silently.
                is FileOperation.RetireFile, is FileOperation.DiscardFile ->
                    error("Replacing existing playlists is not supported on Android yet.")
            }
            onProgress?.invoke(index + 1, plan.operations.size, spaceSavedBytes, originalBytes)
        }
        ExecutionResult(completedOperations = plan.operations.size, stopped = false, spaceSavedBytes = spaceSavedBytes, originalBytes = originalBytes)
    }

    /**
     * Early warning before anything is touched. Operations run one at a time, so the queue needs the
     * peak amount in use at one moment, not the sum of every operation's worst case; sources that are
     * deleted or replaced hand their space back as the queue advances. Each operation re-checks its
     * own needs when it starts.
     */
    private fun preflightStorage(root: DocumentFile, plan: OperationPlan) {
        val steps = plan.operations.mapNotNull { operation ->
            val source = when (operation) {
                is FileOperation.ConvertWithTool -> operation.sourcePath
                is FileOperation.ConvertToChd -> operation.sourcePath
                is FileOperation.ZipFile -> operation.sourcePath
                else -> return@mapNotNull null
            }
            val input = if (operation is FileOperation.ConvertToChd) chdmanRunner.inputBytes(root, source) else sourceSize(root, source)
            val output = pup.app.mimir.domain.StorageBudget.outputBound(input)
            when (operation) {
                is FileOperation.ConvertWithTool ->
                    if (operation.tool.replacesSource) StorageStep(0L, output, freedBytes = input)
                    else StorageStep(Math.addExact(input, output), output, freedBytes = if (operation.deleteOriginalFile) input else 0L)
                is FileOperation.ConvertToChd ->
                    StorageStep(Math.addExact(input, output), output, freedBytes = if (operation.deleteOriginalFiles) input else 0L)
                is FileOperation.ZipFile ->
                    StorageStep(if (operation.format == RomArchiveFormat.SevenZip) output else 0L, output, freedBytes = input)
                else -> null
            }
        }
        val need = StoragePeak.of(steps)
        // Compressed Switch outputs receive a precise expanded-size check after header inspection,
        // before the backend starts. This initial pass checks queue growth and staging capacity.
        StorageGuard(context).requireSpace(root.uri, need.cacheBytes, need.destinationBytes)
    }

    private fun archiveRom(
        root: DocumentFile,
        source: DocumentFile,
        operation: FileOperation.ZipFile,
        cancellation: OperationCancellation?,
    ): DocumentFile {
        val checkStopped = {
            if (cancellation?.shouldInterruptCurrentOperation() == true) throw OperationStoppedException()
        }
        val failedCheck = "${operation.targetPath} does not match the ROM. The original was kept."
        val parent = ensureDirectory(root, RelativePaths.parentOf(operation.targetPath))
        val name = RelativePaths.nameOf(operation.targetPath)
        require(parent.listFiles().none { it.name.equals(name, ignoreCase = true) }) {
            "Archive already exists: ${operation.targetPath}"
        }
        val target = parent.createFile("application/octet-stream", name)
            ?: error("Unable to create archive: ${operation.targetPath}")
        try {
            require(target.name == name) { "Unable to reserve archive name: ${operation.targetPath}" }
            val digest = OutputChecks.newDigest()
            context.contentResolver.openInputStream(source.uri).use { stream ->
                requireNotNull(stream) { "Unable to read ${operation.sourcePath}" }
                // Fingerprints the ROM while it is read, to compare with what ended up in the archive.
                val input = DigestInputStream(stream, digest)
                if (operation.format == RomArchiveFormat.SevenZip) {
                    // 7z patches its header after compression, so it needs a seekable file.
                    val stagedArchive = File.createTempFile("rom-", ".7z", context.cacheDir)
                    try {
                        RomArchiveWriter.writeSevenZip(input, stagedArchive, operation.archiveEntryName, checkStopped)
                        require(OutputChecks.sevenZipHolds(stagedArchive, operation.archiveEntryName, digest.hex(), checkStopped)) { failedCheck }
                        context.contentResolver.openOutputStream(target.uri, "w").use { output ->
                            requireNotNull(output) { "Unable to write ${operation.targetPath}" }
                            stagedArchive.inputStream().use { it.copyTo(output) }
                        }
                        requireComplete(target, stagedArchive.length(), operation.targetPath)
                    } finally {
                        stagedArchive.delete()
                    }
                } else {
                    context.contentResolver.openOutputStream(target.uri, "w").use { output ->
                        requireNotNull(output) { "Unable to write ${operation.targetPath}" }
                        RomArchiveWriter.writeZip(input, output, operation.archiveEntryName, checkStopped)
                    }
                    val matches = requireNotNull(context.contentResolver.openInputStream(target.uri)) { "Unable to read ${operation.targetPath}" }
                        .use { OutputChecks.zipHolds(it, operation.archiveEntryName, digest.hex(), checkStopped) }
                    require(matches) { failedCheck }
                }
            }
            checkStopped()
            return target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    /**
     * Deletes work files that a killed or crashed batch left in the app cache. A normal run deletes
     * its own, but if the app dies mid-conversion they stay behind, and each one can be gigabytes.
     * Only call this when no batch is running.
     */
    fun clearLeftoverWork() {
        val cache = context.cacheDir
        listOf("converter", "chdman").forEach { File(cache, it).deleteRecursively() }
        cache.listFiles()
            ?.filter { file ->
                file.isFile && (
                    LEFTOVER_PREFIXES.any { file.name.startsWith(it) } ||
                        (file.name.startsWith("rom-") && file.name.endsWith(".7z"))
                    )
            }
            ?.forEach { it.delete() }
    }

    private companion object {
        val LEFTOVER_PREFIXES = listOf("converter-output-", "chdman-output-")
    }

    fun deleteOutputFile(rootUri: Uri, relativePath: String): Result<Unit> = runCatching {
        val root = DocumentFile.fromTreeUri(context, rootUri)
            ?: error("Unable to access selected output folder.")
        val file = root.findRelative(relativePath) ?: error("Missing shortcut: $relativePath")
        require(file.delete()) { "Failed to delete shortcut: $relativePath" }
    }

    /**
     * Writes a converted file from the cache back to the ROM folder, filling the last slice of the
     * bar. Stop isn't checked here, since stopping halfway would leave a broken file behind.
     */
    private fun writeBack(output: File, target: OutputStream, onProgress: ((Float) -> Unit)?) {
        val progress = ByteProgress(output.length(), onProgress?.slice(ConversionPhases.VERIFIED, 1f))
        output.inputStream().use { input -> copyWithProgress(input, target, progress) }
    }

    /** Fails when [target] is not exactly [expectedBytes] long, such as when a card was pulled out mid-write. */
    private fun requireComplete(target: DocumentFile, expectedBytes: Long, path: String) {
        require(target.length() == expectedBytes) { "$path was not written completely. The original was kept." }
    }

    private fun ensureDirectory(root: DocumentFile, relativePath: String): DocumentFile {
        val parts = relativePath.split('/').filter { it.isNotBlank() }
        var current = root
        parts.forEach { part ->
            current = current.findFile(part) ?: current.createDirectory(part)
            ?: error("Unable to create directory: $relativePath")
        }
        return current
    }

    private fun findDirectory(root: DocumentFile, relativePath: String): DocumentFile? {
        val parts = relativePath.split('/').filter { it.isNotBlank() }
        var current = root
        parts.forEach { part ->
            current = current.findFile(part) ?: return null
        }
        return current.takeIf { it.isDirectory }
    }

    private fun sourceSize(root: DocumentFile, relativePath: String): Long =
        root.findRelative(relativePath)?.length()?.coerceAtLeast(0L) ?: 0L

    private fun createFile(root: DocumentFile, relativePath: String): DocumentFile {
        val parentPath = RelativePaths.parentOf(relativePath)
        val fileName = RelativePaths.nameOf(relativePath)
        val parent = ensureDirectory(root, parentPath)
        parent.findFile(fileName)?.delete()
        return parent.createFile(mimeTypeFor(fileName), fileName)
            ?: error("Unable to create file: $relativePath")
    }

    private fun mimeTypeFor(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "")
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase())
            ?: "application/octet-stream"
    }
}
