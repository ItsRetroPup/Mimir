package pup.app.mimir.data

import android.content.Context
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import pup.app.mimir.data.OutputChecks.hex
import pup.app.mimir.domain.StorageBudget
import pup.app.mimir.domain.ConverterBackend
import pup.app.mimir.domain.ConverterTool
import pup.app.mimir.domain.FileOperation
import pup.app.mimir.domain.ThreeDsRom
import pup.app.mimir.domain.ThreeDsRomState
import java.io.File
import java.security.DigestInputStream
import java.util.UUID

/** Runs a bundled ARM64 command-line converter against a staged Storage Access Framework file. */
class NativeConverterRunner(private val context: Context) {
    data class ConversionResult(val output: File)

    fun convert(
        root: DocumentFile,
        operation: FileOperation.ConvertWithTool,
        cancellation: OperationCancellation? = null,
        onProgress: ((Float) -> Unit)? = null,
    ): ConversionResult {
        val executableName = when (val backend = operation.tool.backend) {
            is ConverterBackend.NativeExecutable -> backend.fileName
            ConverterBackend.EmbeddedPython -> return convertNsz(root, operation, cancellation, onProgress)
            ConverterBackend.InPlaceKotlin -> error("${operation.tool.displayName} conversions are run by XisoRunner.")
        }
        val executable = File(context.applicationInfo.nativeLibraryDir, executableName)
        require(executable.isFile && executable.canExecute()) {
            "${operation.tool.displayName} is not bundled for this device's CPU architecture."
        }
        val source = root.findRelative(operation.sourcePath)
            ?: error("Missing source image: ${operation.sourcePath}")
        StorageGuard(context).requireSpace(root.uri, Math.addExact(source.length(), StorageBudget.outputBound(source.length())), StorageBudget.outputBound(source.length()))
        if (operation.tool == ConverterTool.AzaharZcci) requireCompressible3dsRom(source, operation.sourcePath)
        val workspace = File(context.cacheDir, "converter/${UUID.randomUUID()}")
        require(workspace.mkdirs()) { "Unable to prepare converter workspace." }
        try {
            val (stagedSource, sourceDigest) = stageSource(source, workspace, operation, cancellation, onProgress)
            val converterProgress = onProgress?.slice(ConversionPhases.STAGED, ConversionPhases.CONVERTED)
            val expectedOutput = File(workspace, File(operation.targetPath).name)
            val command = commandFor(operation.tool, executable, stagedSource, workspace, expectedOutput)
            val failure = "${operation.tool.displayName} failed to convert ${operation.sourcePath}."
            runConverterProcess(command, workspace, failure, cancellation, converterProgress)
            require(expectedOutput.isFile) { failure }
            // The staged copy is no longer needed, and removing it makes room for the check.
            stagedSource.delete()
            val restoredDigest = restoredDigest(operation.tool, executable, expectedOutput, workspace, cancellation,
                onProgress?.slice(ConversionPhases.CONVERTED, ConversionPhases.VERIFIED))
            require(restoredDigest == sourceDigest) {
                "The new ${operation.tool.badge} for ${operation.sourcePath} does not match the original. The original was kept."
            }
            val retainedOutput = File(context.cacheDir, "converter-output-${UUID.randomUUID()}.${operation.tool.outputExtension}")
            require(expectedOutput.renameTo(retainedOutput)) { "Unable to retain converted output." }
            return ConversionResult(retainedOutput)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private fun convertNsz(
        root: DocumentFile,
        operation: FileOperation.ConvertWithTool,
        cancellation: OperationCancellation?,
        onProgress: ((Float) -> Unit)?,
    ): ConversionResult {
        val source = root.findRelative(operation.sourcePath)
            ?: error("Missing source package: ${operation.sourcePath}")
        StorageGuard(context).requireSpace(root.uri, source.length(), 0)
        val workspace = File(context.cacheDir, "converter/${UUID.randomUUID()}")
        require(workspace.mkdirs()) { "Unable to prepare converter workspace." }
        try {
            val startedAt = System.nanoTime()
            Log.i(TAG, "NSZ conversion started: ${operation.sourcePath} (${source.length()} bytes)")
            val (stagedSource, _) = stageSource(source, workspace, operation, cancellation, onProgress)
            val expectedOutput = File(workspace, File(operation.targetPath).name)
            val keysFile = File(context.filesDir, "nsz/prod.keys")
            require(keysFile.isFile && keysFile.length() > 0L) {
                "Import a prod.keys file before converting Switch packages."
            }
            // Both directions share this staging and key handling; only the Python entry point differs.
            val pythonFunction = when (operation.tool) {
                ConverterTool.NszNsp, ConverterTool.XczXci -> "decompress_nsz"
                ConverterTool.NspNsz -> "compress_nsp"
                ConverterTool.XciXcz -> "compress_xci"
                else -> error("${operation.tool.displayName} does not run in the embedded Python runtime.")
            }
            val callback = NszConversionCallback(cancellation, onProgress?.slice(ConversionPhases.STAGED, ConversionPhases.VERIFIED))
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context))
            }
            val module = Python.getInstance().getModule("mimir_nsz")
            val outputBound = if (operation.tool == ConverterTool.NszNsp || operation.tool == ConverterTool.XczXci) {
                module.callAttr("estimate_output_size", stagedSource.absolutePath, keysFile.absolutePath).toLong()
            } else StorageBudget.outputBound(source.length())
            StorageGuard(context).requireSpace(root.uri, outputBound, outputBound)
            try {
                Python.getInstance()
                    .getModule("mimir_nsz")
                    .callAttr(
                        pythonFunction,
                        stagedSource.absolutePath,
                        expectedOutput.absolutePath,
                        keysFile.absolutePath,
                        callback,
                    )
            } catch (error: Exception) {
                Log.e(TAG, "NSZ conversion failed: ${operation.sourcePath}", error)
                if (cancellation?.shouldInterruptCurrentOperation() == true) {
                    throw OperationStoppedException("Conversion stopped by user.")
                }
                throw error
            }
            require(expectedOutput.isFile) {
                "NSZ failed to convert ${operation.sourcePath}."
            }
            val retainedOutput = File(context.cacheDir, "converter-output-${UUID.randomUUID()}.${operation.tool.outputExtension}")
            require(expectedOutput.renameTo(retainedOutput)) { "Unable to retain converted output." }
            Log.i(
                TAG,
                "NSZ conversion completed: ${operation.sourcePath} -> ${retainedOutput.length()} bytes " +
                    "in ${(System.nanoTime() - startedAt) / 1_000_000_000L}s",
            )
            return ConversionResult(retainedOutput)
        } finally {
            workspace.deleteRecursively()
        }
    }

    /**
     * Copies the source into the cache workspace, filling the first slice of the progress bar.
     * Without this, a large image on an SD card sits at 0% for the whole copy. Also returns the
     * source's digest, worked out during the copy so the file is only read once.
     */
    private fun stageSource(
        source: DocumentFile,
        workspace: File,
        operation: FileOperation.ConvertWithTool,
        cancellation: OperationCancellation?,
        onProgress: ((Float) -> Unit)?,
    ): Pair<File, String> {
        val originalName = source.name ?: error("Source image has no name.")
        val stagedSource = File(workspace, originalName.substringBeforeLast('.') + "." + originalName.substringAfterLast('.').lowercase())
        val digest = OutputChecks.newDigest()
        val progress = ByteProgress(source.length(), onProgress?.slice(0f, ConversionPhases.STAGED))
        context.contentResolver.openInputStream(source.uri).use { input ->
            requireNotNull(input) { "Unable to read ${operation.sourcePath}" }
            stagedSource.outputStream().use { output ->
                copyWithProgress(DigestInputStream(input, digest), output, progress, cancellation?.let { it::shouldInterruptCurrentOperation })
            }
        }
        return stagedSource to digest.hex()
    }

    /** The digest of the game inside [output], worked out by the same tool that made it. */
    private fun restoredDigest(
        tool: ConverterTool,
        executable: File,
        output: File,
        workspace: File,
        cancellation: OperationCancellation?,
        onProgress: ((Float) -> Unit)?,
    ): String? {
        val failure = "The new ${tool.badge} failed its check. The original was kept."
        return when (tool) {
            // DolphinTool can work out the digest of the disc inside an RVZ without unpacking it first.
            ConverterTool.DolphinRvz -> OutputChecks.sha1In(
                runConverterProcess(listOf(executable.absolutePath, "verify", "-i", output.absolutePath, "-a", "sha1"), workspace, failure, cancellation, onProgress),
            )
            // Azahar has no such command, so unpack the ROM again and read that.
            ConverterTool.AzaharZcci -> {
                val restoredFolder = File(workspace, "verify")
                require(restoredFolder.mkdirs()) { "Unable to prepare converter workspace." }
                runConverterProcess(listOf(executable.absolutePath, "-x", output.absolutePath, "-o", restoredFolder.absolutePath), workspace, failure, cancellation, onProgress)
                val restored = requireNotNull(restoredFolder.listFiles()?.singleOrNull { it.isFile }) { failure }
                restored.inputStream().use { input ->
                    OutputChecks.digest(input) {
                        if (cancellation?.shouldInterruptCurrentOperation() == true) throw OperationStoppedException("Conversion stopped by user.")
                    }
                }
            }
            else -> error("${tool.displayName} is not checked here.")
        }
    }

    /**
     * Fails early, before a multi-gigabyte copy, when Azahar would refuse the ROM anyway. Azahar
     * only reports "Failed to get compress info", which doesn't say what is wrong with the file.
     */
    private fun requireCompressible3dsRom(source: DocumentFile, sourcePath: String) {
        val state = runCatching { context.withImageReader(source.uri, ThreeDsRom::inspect) }.getOrNull()
        require(state != ThreeDsRomState.Encrypted) {
            "$sourcePath is an encrypted 3DS ROM. Azahar can only compress decrypted ROMs, so decrypt it first."
        }
        require(state != ThreeDsRomState.AlreadyCompressed) {
            "$sourcePath is already compressed with Z3DS, so there is nothing to do."
        }
    }

    private fun commandFor(
        tool: ConverterTool,
        executable: File,
        source: File,
        workspace: File,
        output: File,
    ): List<String> = when (tool) {
        ConverterTool.DolphinRvz -> listOf(
            executable.absolutePath, "convert", "-i", source.absolutePath, "-o", output.absolutePath,
            "-f", "rvz", "-b", "131072", "-c", "zstd", "-l", "5",
        )
        ConverterTool.AzaharZcci -> listOf(
            executable.absolutePath, "-c", source.absolutePath, "-o", workspace.absolutePath,
        )
        ConverterTool.Chd, ConverterTool.NszNsp, ConverterTool.NspNsz, ConverterTool.XciXcz, ConverterTool.XczXci, ConverterTool.XboxXiso ->
            error("${tool.displayName} is not run through NativeConverterRunner's command line.")
    }

    private companion object {
        const val TAG = "Mimir.NSZ"
    }
}

class NszConversionCallback(
    private val cancellation: OperationCancellation?,
    private val progress: ((Float) -> Unit)?,
) {
    fun isCancellationRequested(): Boolean = cancellation?.shouldInterruptCurrentOperation() == true

    fun onProgress(value: Double) {
        progress?.invoke(value.toFloat().coerceIn(0f, 1f))
    }
}
