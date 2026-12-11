package pup.app.mimir.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant

@Serializable
data class HashRow(val path: String, val size: Long, val crc32: String, val md5: String, val sha1: String, val sha256: String)

/**
 * Hashes every file under a folder (using the [HashCache] where it can) and saves the result as
 * JSON, CSV or a web page. Files are only read, never changed. Paths in the report are relative to
 * the folder you chose, so a report can be shared without revealing your home folder.
 */
@Serializable
data class HashReport(val generatedAt: String, val folder: String, val files: List<HashRow>) {
    fun toJson(): String = pretty.encodeToString(this)

    fun toCsv(): String = (listOf("path,size,crc32,md5,sha1,sha256") + files.map { r ->
        listOf(r.path, r.size.toString(), r.crc32, r.md5, r.sha1, r.sha256).joinToString(",") { ReportText.csvCell(it) }
    }).joinToString("\r\n", postfix = "\r\n")

    fun toHtml(): String {
        val rows = files.joinToString("\n") { r ->
            "<tr><td>${ReportText.html(r.path)}</td><td class=\"n\">${RunReport.formatBytes(r.size)}</td><td><code>${r.crc32}</code></td><td><code>${r.md5}</code></td><td><code>${r.sha1}</code></td><td><code>${r.sha256}</code></td></tr>"
        }
        return """<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Mimir hash report</title>
<style>body{font:14px system-ui,sans-serif;margin:2rem;color:#111}table{border-collapse:collapse;width:100%}th,td{border-bottom:1px solid #ddd;padding:6px 8px;text-align:left;vertical-align:top}td.n{text-align:right;white-space:nowrap}code{font-size:12px;word-break:break-all}th{background:#f4f4f4}</style></head>
<body><h1>Mimir hash report</h1>
<p>Generated ${ReportText.html(generatedAt)}. Folder: ${ReportText.html(folder)}. ${files.size} files.</p>
<table><thead><tr><th>File</th><th>Size</th><th>CRC32</th><th>MD5</th><th>SHA-1</th><th>SHA-256</th></tr></thead>
<tbody>
$rows
</tbody></table></body></html>
"""
    }

    companion object {
        private val pretty = Json { prettyPrint = true; encodeDefaults = true }

        /** What a scan did, for the screen to show: how many files were read from disk and how many came from the cache. */
        class Progress(val done: Int, val total: Int, val current: String, val fromCache: Int)

        /**
         * Walks [root] and hashes every regular file. Symbolic links are not followed, and Mimir's own
         * work folders (".mimir-…") are skipped. The cache is saved every so often and at the end, so
         * stopping a long scan still keeps what was finished.
         */
        fun scan(root: Path, cache: HashCache, token: StopToken, now: Instant = Instant.now(), include: (String) -> Boolean = { true }, skipped: MutableList<String>? = null, progress: (Progress) -> Unit = {}): HashReport {
            val paths = mutableListOf<Path>()
            Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                    token.check()
                    return if (dir != root && dir.fileName.toString().startsWith(".mimir-")) java.nio.file.FileVisitResult.SKIP_SUBTREE else java.nio.file.FileVisitResult.CONTINUE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                    token.check()
                    if (attrs.isRegularFile) { if (include(file.fileName.toString())) paths.add(file) else skipped?.add(root.relativize(file).toString().replace('\\', '/')) }
                    return java.nio.file.FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(file: Path, exc: java.io.IOException) = java.nio.file.FileVisitResult.CONTINUE
            })
            paths.sortBy { it.toString().lowercase() }
            val rows = mutableListOf<HashRow>(); var cached = 0
            try {
                paths.forEachIndexed { index, path ->
                    token.check()
                    val relative = root.relativize(path).toString().replace('\\', '/')
                    progress(Progress(index, paths.size, relative, cached))
                    val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    val modified = attrs.lastModifiedTime().toMillis()
                    val hashes = cache.get(path, attrs.size(), modified)?.also { cached++ }
                        ?: FileHashes.compute(path, token).also { cache.put(path, attrs.size(), modified, it) }
                    rows += HashRow(relative, hashes.size, hashes.crc32, hashes.md5, hashes.sha1, hashes.sha256)
                    if (index % 50 == 49) cache.save()
                }
            } finally { cache.save() }
            progress(Progress(paths.size, paths.size, "", cached))
            return HashReport(now.toString(), root.fileName?.toString() ?: root.toString(), rows)
        }
    }
}
