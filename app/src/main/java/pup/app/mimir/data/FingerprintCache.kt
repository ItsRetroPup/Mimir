package pup.app.mimir.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import pup.app.mimir.domain.*
import java.io.File
import java.security.MessageDigest

/** Disposable cache: catalogue changes still rematch the stored content fingerprints. */
internal class FingerprintCache(context: Context) {
    private val directory = File(context.cacheDir, "fingerprints-v1").apply { mkdirs() }
    private fun stamp(uri: Uri, size: Long, modified: Long, kind: String) = FingerprintStamp("$uri|$kind", size, modified, 1)
    private fun path(stamp: FingerprintStamp): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(stamp.identity.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.json")
    }
    fun read(uri: Uri, size: Long, modified: Long, kind: String): List<LibraryContent>? = runCatching {
        val current = stamp(uri, size, modified, kind)
        if (current.modified <= 0 || current.size <= 0) return null
        val entry = JSONObject(path(current).readText())
        val previous = FingerprintStamp(entry.getString("identity"), entry.getLong("size"), entry.getLong("modified"), entry.getInt("version"))
        if (!previous.reusableFor(current)) return null
        val contents = entry.getJSONArray("contents")
        List(contents.length()) { i ->
            val item = contents.getJSONObject(i)
            LibraryContent(item.getString("path"), RomFingerprint(item.getLong("size"), item.getString("crc"), item.getString("md5"), item.getString("sha1"), item.getString("sha256")))
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()
    fun write(uri: Uri, size: Long, modified: Long, kind: String, contents: List<LibraryContent>) {
        runCatching {
            val current = stamp(uri, size, modified, kind)
            if (current.modified <= 0 || current.size <= 0 || contents.isEmpty()) return
            val items = JSONArray()
            contents.forEach { content -> items.put(JSONObject().put("path", content.path).put("size", content.hash.size).put("crc", content.hash.crc).put("md5", content.hash.md5).put("sha1", content.hash.sha1).put("sha256", content.hash.sha256)) }
            val entry = JSONObject().put("identity", current.identity).put("size", current.size).put("modified", current.modified).put("version", current.version).put("contents", items)
            val target = path(current)
            val temp = File.createTempFile("hash-", ".tmp", directory)
            try { temp.writeText(entry.toString()); temp.renameTo(target) } finally { temp.delete() }
        }
    }
}
