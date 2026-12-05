package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import pup.app.mimir.domain.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.concurrent.thread

/** Reconstructs into a disposable workspace; library containers are always read-only. */
internal class DeepDiscScanner(private val context: Context) {
    fun scan(source: DocumentFile, extension: String, root: Uri, checkActive: () -> Unit, progress: (String) -> Unit): List<LibraryContent> {
        val workspace = File(context.cacheDir, "deep-scan/${UUID.randomUUID()}")
        val compressed = source.length()
        val expanded = context.withImageReader(source.uri) { reader, size ->
            val header = ByteArray(minOf(size, 128).toInt())
            reader.readFully(0, header, 0, header.size)
            if (extension == "chd") {
                require(header.size >= 64 && String(header, 0, 8) == "MComprHD" && ByteBuffer.wrap(header, 12, 4).int == 5) { "Deep scans support CHD v5 images." }
                ByteBuffer.wrap(header, 32, 8).order(ByteOrder.BIG_ENDIAN).long.also { require(it > 0) }
            } else {
                // RVZ stores the original ISO size in the WIA header at byte 36, big-endian.
                require(header.size >= 44 && String(header, 0, 3) == "RVZ") { "Invalid RVZ header." }
                ByteBuffer.wrap(header, 36, 8).order(ByteOrder.BIG_ENDIAN).long.also { require(it > 0 && it < (1L shl 48)) }
            }
        }
        StorageGuard(context).requireSpace(root, Math.addExact(compressed, StorageBudget.outputBound(expanded)), 0)
        progress("Deep scan: ${source.name} · temporary space about ${android.text.format.Formatter.formatFileSize(context, compressed + expanded)}")
        require(workspace.mkdirs())
        try {
            val staged = File(workspace, "source.$extension")
            requireNotNull(context.contentResolver.openInputStream(source.uri)).use { input -> staged.outputStream().use { output ->
                val buffer = ByteArray(1024 * 1024)
                while (true) { checkActive(); val n = input.read(buffer); if (n < 0) break; output.write(buffer, 0, n) }
            } }
            val output = File(workspace, "disc.iso")
            if (extension == "rvz") {
                run(listOf(binary("libdolphintool.so"), "convert", "-i", staged.path, "-o", output.path, "-f", "iso"), checkActive)
            } else {
                val tool = binary("libchdman.so")
                val info = run(listOf(tool, "info", "-i", staged.path), checkActive)
                if (info.contains("CHT2") || info.contains("CHTR") || info.contains("CHGD") || info.contains("CHGT")) {
                    run(listOf(tool, "extractcd", "-i", staged.path, "-o", File(workspace, "disc.cue").path, "-sb"), checkActive)
                    val cue = File(workspace, "disc.cue")
                    val tracks = LibraryRepository.trackNames("disc.cue", cue.readText())
                    require(tracks.isNotEmpty()) { "CHD extraction did not produce tracks." }
                    return tracks.map { name ->
                        require(File(name).name == name) { "Unexpected extracted track path." }
                        LibraryContent(name, File(workspace, name).inputStream().use { RomFingerprint.read(it, checkActive) })
                    }
                }
                require(info.contains("DVD")) { "This CHD is not a supported CD/DVD image." }
                run(listOf(tool, "extractdvd", "-i", staged.path, "-o", output.path), checkActive)
            }
            return listOf(LibraryContent("disc.iso", output.inputStream().use { RomFingerprint.read(it, checkActive) }))
        } finally { workspace.deleteRecursively() }
    }
    private fun binary(name: String): String = File(context.applicationInfo.nativeLibraryDir, name).also { require(it.canExecute()) { "Missing deep-scan backend: $name" } }.path
    private fun run(command: List<String>, checkActive: () -> Unit): String {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = thread(isDaemon = true) { process.inputStream.bufferedReader().useLines { lines -> lines.forEach { synchronized(output) { if (output.length < 16000) output.appendLine(it) } } } }
        try {
            while (process.isAlive) { checkActive(); Thread.sleep(100) }
            reader.join()
            require(process.waitFor() == 0) { "Disc reconstruction failed: $output" }
            return output.toString()
        } finally { if (process.isAlive) process.destroyForcibly(); reader.join() }
    }
}
