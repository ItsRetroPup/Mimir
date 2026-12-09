package pup.app.mimir.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Remembers the hashes of files you have already hashed, so a big library is not read again on every scan.
 *
 * It is only a speed-up and can always be rebuilt: delete the file (or press "Clear hash cache") and the
 * next scan simply hashes everything again. An entry counts only while the file's size and modified time
 * are exactly what they were, so a changed file is never reported with an old hash. If the cache file is
 * damaged it is ignored.
 */
class HashCache(private val file: Path?) {
    @Serializable private class Entry(val size: Long, val modified: Long, val hashes: FileHashes)
    @Serializable private class Stored(val version: Int = 1, val entries: Map<String, Entry> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }
    private val entries = LinkedHashMap<String, Entry>()
    private var dirty = false

    init {
        if (file != null && Files.isRegularFile(file)) {
            runCatching { json.decodeFromString<Stored>(Files.readString(file)) }.onSuccess { entries.putAll(it.entries) }
        }
    }

    val size: Int get() = synchronized(entries) { entries.size }

    /** The remembered hashes for [path], but only if the file still has the same size and modified time. */
    fun get(path: Path, size: Long, modified: Long): FileHashes? = synchronized(entries) {
        entries[path.toString()]?.takeIf { it.size == size && it.modified == modified && it.hashes.size == size }?.hashes
    }

    fun put(path: Path, size: Long, modified: Long, hashes: FileHashes) = synchronized(entries) {
        entries[path.toString()] = Entry(size, modified, hashes); dirty = true
    }

    /** Writes the cache if anything changed. A failed save is harmless: the cache is only a convenience. */
    fun save() {
        val target = file ?: return
        val text = synchronized(entries) {
            if (!dirty) return
            dirty = false
            json.encodeToString(Stored.serializer(), Stored(entries = LinkedHashMap(entries)))
        }
        runCatching {
            Files.createDirectories(target.parent)
            val temp = Files.createTempFile(target.parent, ".hash-cache-", ".tmp")
            try { Files.writeString(temp, text); Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING) } finally { Files.deleteIfExists(temp) }
        }
    }

    fun clear() {
        synchronized(entries) { entries.clear(); dirty = false }
        file?.let { runCatching { Files.deleteIfExists(it) } }
    }
}
