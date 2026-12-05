package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.system.Os
import android.text.format.Formatter
import pup.app.mimir.domain.StorageBudget
import java.io.File

/** SAF providers may not expose volume capacity. Unknown capacity is never treated as free space. */
internal class StorageGuard(private val context: Context) {
    fun directory(uri: Uri): File? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            context.getSystemService(StorageManager::class.java)?.getStorageVolume(uri)?.directory?.let { return@runCatching it }
        }
        if (uri.authority != "com.android.externalstorage.documents") return@runCatching null
        val volume = DocumentsContract.getTreeDocumentId(uri).substringBefore(':')
        if (volume.equals("primary", true)) Environment.getExternalStorageDirectory()
        else context.getExternalFilesDirs(null).filterNotNull().map { File(it.path.substringBefore("/Android/")) }
            .firstOrNull { it.name.equals(volume, true) }
    }.getOrNull()

    fun requireSpace(root: Uri, cacheBytes: Long, destinationBytes: Long) {
        val destination = directory(root)
        val same = destination != null && runCatching { Os.stat(destination.path).st_dev == Os.stat(context.cacheDir.path).st_dev }.getOrDefault(false)
        val (cache, output) = StorageBudget(cacheBytes, destinationBytes).required(same)
        check(context.cacheDir, cache, if (same) "Internal storage (temporary files and output)" else "Internal temporary storage")
        if (destination != null && !same) check(destination, output, "Output storage")
    }
    private fun check(directory: File, required: Long, label: String) {
        if (required == 0L) return
        val available = directory.usableSpace
        require(available >= required) {
            "$label needs ${Formatter.formatFileSize(context, required)}; ${Formatter.formatFileSize(context, available)} is available. Free space and try again."
        }
    }
}
