package pup.app.mimir.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Lists the regular files under a folder (relative paths with "/"), skipping hidden folders and files. */
internal object FileWalk {
    fun paths(root: Path, token: StopToken): List<String> {
        val found = mutableListOf<String>()
        Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                token.check()
                return if (dir != root && dir.fileName.toString().startsWith(".")) java.nio.file.FileVisitResult.SKIP_SUBTREE else java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                token.check()
                if (attrs.isRegularFile && !file.fileName.toString().startsWith(".")) found += root.relativize(file).toString().replace('\\', '/')
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: java.io.IOException) = java.nio.file.FileVisitResult.CONTINUE
        })
        return found
    }
}

internal class SdSafeUiState {
    var folder by mutableStateOf("")
    var root by mutableStateOf("")
    var plan by mutableStateOf<RenamePlan?>(null)
    var running by mutableStateOf(false)
}

@Composable
internal fun SdSafeScreen(state: SdSafeUiState, journal: Path, scope: CoroutineScope, defaultFolder: String, notify: (String) -> Unit) {
    var folder by state::folder
    LaunchedEffect(defaultFolder) { if (folder.isBlank()) folder = defaultFolder }
    fun start() {
        val root = runCatching { SafeFiles.checked(Path.of(folder)) }.getOrNull()
        if (root == null || !Files.isDirectory(root)) { notify("Choose an existing folder."); return }
        state.running = true; state.plan = null; state.root = root.toString()
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { FatSafeNames.plan(FileWalk.paths(root, StopToken())) } }
                .onSuccess { state.plan = it }
                .onFailure { notify(it.message.orEmpty()) }
            state.running = false
        }
    }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("SD card names", style = MaterialTheme.typography.headlineMedium)
        Text("Finds file names that an SD card (FAT32 or exFAT) can't store, such as a colon or question mark, a trailing dot, a reserved name like CON, or a name over 255 characters, and suggests safe ones. Only file names change. Nothing is overwritten or deleted, and you can undo.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathField("Folder (for example your SD card's ROM folder)", folder, !state.running, { folder = it; state.plan = null }, onEnter = ::start) { choosePath(true)?.let { folder = it; state.plan = null } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = folder.isNotBlank() && !state.running, onClick = ::start) { Text(if (state.running) "Checking…" else "Check names") }
        }
        if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.plan?.let { plan ->
            RenamePreview(plan, state.root, journal, scope, notify, "Names are checked against FAT32/exFAT rules. Playlists (.m3u) and disc files (.cue, .gdi) that mention a renamed file are not updated, so check those games afterwards.") { state.plan = null }
        }
    }
}
