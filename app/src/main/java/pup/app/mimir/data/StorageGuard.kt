package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.system.Os
import android.text.format.Formatter
import pup.app.mimir.R
import pup.app.mimir.domain.StorageBudget
import pup.app.mimir.ui.inAppLanguage
import java.io.File

/** Thrown when a storage check fails. [area] says which storage ran short so callers can word it for their task. */
internal class InsufficientStorageException(
    val area: Area,
    val requiredBytes: Long,
    val availableBytes: Long,
    message: String,
) : IllegalStateException(message) {
    enum class Area { InternalShared, InternalTemporary, Output }
}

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
        check(context.cacheDir, cache, if (same) InsufficientStorageException.Area.InternalShared else InsufficientStorageException.Area.InternalTemporary)
        if (destination != null && !same) check(destination, output, InsufficientStorageException.Area.Output)
    }
    private fun check(directory: File, required: Long, area: InsufficientStorageException.Area) {
        if (required == 0L) return
        val available = directory.usableSpace
        if (available >= required) return
        val strings = context.inAppLanguage()
        val label = strings.getString(when (area) {
            InsufficientStorageException.Area.InternalShared -> R.string.msg_storage_internal_shared
            InsufficientStorageException.Area.InternalTemporary -> R.string.msg_storage_internal_temporary
            InsufficientStorageException.Area.Output -> R.string.msg_storage_output
        })
        throw InsufficientStorageException(
            area, required, available,
            strings.getString(R.string.msg_storage_needs, label, Formatter.formatFileSize(context, required), Formatter.formatFileSize(context, available)),
        )
    }
}
