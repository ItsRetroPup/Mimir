package pup.app.mimir.data

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import pup.app.mimir.domain.FileOperation
import pup.app.mimir.domain.Xiso

/**
 * Rewrites Xbox disc images as trimmed XISOs directly through the Storage Access Framework, without
 * staging the multi-gigabyte source in the app cache. The XISO keeps the source image's name.
 */
class XisoRunner(private val context: Context) {
    /** Returns the XDVDFS partition offset, 0 for an existing XISO, or null for a non-Xbox image. */
    fun partitionOffset(file: DocumentFile): Long? = runCatching {
        context.withImageReader(file.uri) { reader, size -> Xiso.findPartitionOffset(reader, size) }
    }.getOrNull()

    /** Replaces the source image with its XISO and returns the new image size in bytes. */
    fun convertInPlace(
        root: DocumentFile,
        operation: FileOperation.ConvertWithTool,
        cancellation: OperationCancellation? = null,
        onProgress: ((Float) -> Unit)? = null,
    ): Long {
        val source = root.findRelative(operation.sourcePath)
            ?: error("Missing source image: ${operation.sourcePath}")
        StorageGuard(context).requireSpace(root.uri, 0, pup.app.mimir.domain.StorageBudget.outputBound(source.length()))
        val sourceName = source.name ?: error("Source image has no name.")
        val parent = source.parentFile ?: error("Unable to access the folder containing ${operation.sourcePath}")
        val tempName = "$sourceName$TEMP_SUFFIX"
        parent.findFile(tempName)?.delete()
        val temp = parent.createFile("application/octet-stream", tempName)
            ?: error("Unable to create a temporary XISO next to ${operation.sourcePath}")
        val checkStopped = {
            if (cancellation?.shouldInterruptCurrentOperation() == true) {
                throw OperationStoppedException("Conversion stopped by user.")
            }
        }
        val outputSize = try {
            context.contentResolver.openOutputStream(temp.uri, "w").use { output ->
                requireNotNull(output) { "Unable to write ${temp.name}" }
                context.withImageReader(source.uri) { reader, size ->
                    Xiso.rewrite(
                        reader = reader,
                        imageSize = size,
                        output = output.buffered(OUTPUT_BUFFER_BYTES),
                        onProgress = { onProgress?.invoke(it) },
                        ensureActive = checkStopped,
                    )
                }
            }.also { requireSameGame(source, temp, operation.sourcePath, checkStopped) }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
        require(source.delete()) {
            temp.delete()
            "Failed to replace ${operation.sourcePath} with its XISO."
        }
        require(temp.renameTo(sourceName)) {
            "The XISO for ${operation.sourcePath} was saved as ${temp.name} but could not be renamed."
        }
        return outputSize
    }

    /** Compares every game file in the source and the new XISO, before the source is replaced. */
    private fun requireSameGame(source: DocumentFile, xiso: DocumentFile, path: String, checkStopped: () -> Unit) {
        fun contents(file: DocumentFile) =
            context.withImageReader(file.uri) { reader, size -> Xiso.contentDigest(reader, size, checkStopped) }
        require(contents(source).contentEquals(contents(xiso))) {
            "The XISO for $path does not match the original. The original was kept."
        }
    }

    private companion object {
        const val TEMP_SUFFIX = ".mimir-xiso"
        const val OUTPUT_BUFFER_BYTES = 1024 * 1024
    }
}
