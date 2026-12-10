package pup.app.mimir.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Looks at a folder and reports problems. Only reads: nothing is changed. */
internal object HealthScan {
    private const val MAX_TEXT_BYTES = 1L * 1024 * 1024

    fun run(root: Path, token: StopToken): Pair<Int, List<HealthIssue>> {
        val sizes = LinkedHashMap<String, Long>()
        Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                token.check()
                return if (dir != root && dir.fileName.toString().startsWith(".")) java.nio.file.FileVisitResult.SKIP_SUBTREE else java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                token.check()
                if (attrs.isRegularFile && !file.fileName.toString().startsWith(".")) sizes[root.relativize(file).toString().replace('\\', '/')] = attrs.size()
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: java.io.IOException) = java.nio.file.FileVisitResult.CONTINUE
        })
        val issues = LibraryHealth.check(sizes) { relative ->
            val file = root.resolve(relative)
            runCatching { if (Files.size(file) <= MAX_TEXT_BYTES) Files.readString(file, Charsets.ISO_8859_1) else null }.getOrNull()
        }
        return sizes.size to issues
    }
}

internal class HealthUiState {
    var folder by mutableStateOf("")
    var result by mutableStateOf<Pair<Int, List<HealthIssue>>?>(null)
    var running by mutableStateOf(false)
    var token by mutableStateOf<StopToken?>(null)
}

@Composable
internal fun HealthScreen(state: HealthUiState, scope: CoroutineScope, defaultFolder: String, notify: (String) -> Unit) {
    var folder by state::folder
    LaunchedEffect(defaultFolder) { if (folder.isBlank()) folder = defaultFolder }
    fun start() {
        val root = runCatching { SafeFiles.checked(Path.of(folder)) }.getOrNull()
        if (root == null || !Files.isDirectory(root)) { notify("Choose an existing ROM folder."); return }
        state.running = true; state.result = null
        val stop = StopToken(); state.token = stop
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { HealthScan.run(root, stop) } }
                .onSuccess { state.result = it }
                .onFailure { notify(if (it is WorkStopped) "Check stopped." else it.message.orEmpty()) }
            state.running = false
        }
    }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Health check", style = MaterialTheme.typography.headlineMedium)
        Text("Looks through your ROM folder for things that will break a game or a frontend: playlists and CUE/GDI files that point at missing files, missing discs in a set, empty files, and loose track files nothing uses. Files are only read, never changed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathField("ROM folder", folder, !state.running, { folder = it; state.result = null }, onEnter = ::start) { choosePath(true)?.let { folder = it; state.result = null } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = folder.isNotBlank() && !state.running, onClick = ::start) { Text(if (state.running) "Checking…" else "Run health check") }
            if (state.running) OutlinedButton(onClick = { state.token?.cancelled = true }) { Text("Stop") }
        }
        if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.result?.let { (fileCount, issues) ->
            val problems = issues.count { it.severity == HealthSeverity.Problem }
            Text(if (issues.isEmpty()) "Looked at $fileCount files and found nothing wrong." else "Looked at $fileCount files: $problems problems and ${issues.size - problems} warnings.", style = MaterialTheme.typography.titleMedium)
            if (issues.isNotEmpty()) Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn {
                    items(issues) { issue ->
                        Column(Modifier.fillMaxWidth().padding(12.dp, 8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(issue.severity.label, color = if (issue.severity == HealthSeverity.Problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelMedium)
                                Text(issue.path, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(issue.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
