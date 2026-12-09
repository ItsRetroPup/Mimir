package pup.app.mimir.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.nio.file.Files
import java.nio.file.Path

/** What the hash page remembers while you switch to another page and back. */
internal class HashState {
    var folder by mutableStateOf("")
    var report by mutableStateOf<HashReport?>(null)
    var running by mutableStateOf(false)
    var progress by mutableStateOf<HashReport.Companion.Progress?>(null)
    var token by mutableStateOf<StopToken?>(null)
}

/**
 * Hash report page: pick a folder, hash everything in it (files already hashed and unchanged come from
 * the cache), then save the result. Nothing in the folder is changed.
 */
@Composable
internal fun HashScreen(state: HashState, cache: HashCache, scope: CoroutineScope, defaultFolder: String, notify: (String) -> Unit) {
    var folder by state::folder
    var running by state::running
    LaunchedEffect(defaultFolder) { if (folder.isBlank()) folder = defaultFolder }
    var cacheSize by remember { mutableStateOf(cache.size) }
    val report = state.report
    fun start() {
        val root = runCatching { SafeFiles.checked(Path.of(folder)) }.getOrNull()
        if (root == null || !Files.isDirectory(root)) { notify("Choose an existing folder."); return }
        running = true; state.report = null
        val stop = StopToken(); state.token = stop
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { HashReport.scan(root, cache, stop) { p -> state.progress = p } } }
                .onSuccess { state.report = it }
                .onFailure { notify(if (it is WorkStopped) "Stopped. Hashes finished so far were kept in the cache." else it.message.orEmpty()) }
            running = false; cacheSize = cache.size
        }
    }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Hash report", style = MaterialTheme.typography.headlineMedium)
        Text("Works out the CRC32, MD5, SHA-1 and SHA-256 of every file in a folder, so you can check a collection against a No-Intro or Redump list or keep a record of it. Files are only read, never changed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathField("Folder", folder, !running, { folder = it; state.report = null }, onEnter = ::start) { choosePath(true)?.let { folder = it; state.report = null } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = folder.isNotBlank() && !running, onClick = ::start) { Text(if (running) "Hashing…" else "Hash files") }
            if (running) OutlinedButton(onClick = { state.token?.cancelled = true }) { Text("Stop") }
        }
        if (running) {
            val p = state.progress
            if (p != null && p.total > 0) {
                LinearProgressIndicator(progress = { p.done.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
                Text("${p.done} of ${p.total} files · ${p.fromCache} from the cache · ${p.current}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (report != null) {
            Text("Hashed ${report.files.size} files (${size(report.files.sumOf { it.size })}).", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("HTML page" to "html", "CSV spreadsheet" to "csv", "JSON data" to "json").forEach { (label, extension) ->
                    OutlinedButton(onClick = { saveHashReport(report, extension, notify) }) { Text("Save as $label") }
                }
            }
        }
        if (report != null) DuplicatesSection(report)
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Hash cache: $cacheSize files remembered. It only speeds up repeat scans and is rebuilt if you clear it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(enabled = !running && cacheSize > 0, onClick = { cache.clear(); cacheSize = 0 }) { Text("Clear hash cache") }
        }
    }
}

private fun saveHashReport(report: HashReport, extension: String, notify: (String) -> Unit) {
    val chosen = chooseSaveFile("Save hash report", "mimir-hashes.$extension") ?: return
    val path = Path.of(if (chosen.endsWith(".$extension", true)) chosen else "$chosen.$extension")
    runCatching {
        Files.writeString(path, when (extension) { "csv" -> report.toCsv(); "json" -> report.toJson(); else -> report.toHtml() })
    }.onSuccess { notify("Saved report to $path") }.onFailure { notify("Could not save the report: ${it.message}") }
}

/** Lists identical files found by the hash report. Advice only: nothing is deleted or moved. */
@Composable
private fun ColumnScope.DuplicatesSection(report: HashReport) {
    val groups = remember(report) { DuplicateFinder.find(report.files) }
    if (groups.isEmpty()) { Text("No duplicate files: every file has different contents.", style = MaterialTheme.typography.bodyMedium); return }
    Text("${groups.sumOf { it.paths.size - 1 }} duplicate files, ${size(groups.sumOf { it.wastedBytes })} that could be freed by keeping one copy of each. Mimir only lists them: nothing is deleted.", style = MaterialTheme.typography.titleSmall)
    androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        items(groups, key = { it.sha256 + it.size }) { group ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text("${group.paths.size} copies · ${size(group.size)} each", style = MaterialTheme.typography.labelLarge)
                group.paths.forEachIndexed { i, path -> Text((if (i == 0) "Keep: " else "Copy: ") + path, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
            }
            HorizontalDivider()
        }
    }
}
