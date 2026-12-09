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

/**
 * Looks at a ROM folder and lists every game in it. The list is rebuilt from disk on each scan and is
 * never saved, so it can't go out of date. Files are only looked at, never changed.
 */
internal object LibraryIndex {
    fun scan(root: Path, token: StopToken, progress: (Int) -> Unit = {}): List<LibraryEntry> {
        val files = LinkedHashMap<Path, Long>()
        Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                token.check()
                val hidden = dir != root && (dir.fileName.toString().startsWith(".mimir-") || dir.fileName.toString().startsWith("."))
                return if (hidden) java.nio.file.FileVisitResult.SKIP_SUBTREE else java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                token.check()
                if (attrs.isRegularFile) { files[file] = attrs.size(); if (files.size % 200 == 0) progress(files.size) }
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: java.io.IOException) = java.nio.file.FileVisitResult.CONTINUE
        })
        // A CUE or GDI owns its track files: they are shown as one game, and its size includes the tracks.
        val owned = mutableSetOf<Path>(); val trackBytes = mutableMapOf<Path, Long>()
        for (path in files.keys) {
            if (LibraryKinds.extensionOf(path.fileName.toString()) !in setOf("cue", "gdi")) continue
            token.check()
            val tracks = runCatching { descriptorTracks(path) }.getOrNull().orEmpty().filter { it in files }
            owned += tracks; trackBytes[path] = tracks.sumOf { files.getValue(it) }
        }
        return files.mapNotNull { (path, size) ->
            if (path in owned) return@mapNotNull null
            LibraryKinds.describe(root.relativize(path).toString().replace('\\', '/'), size + (trackBytes[path] ?: 0L))
        }
    }
}

/** What the Library page remembers while you visit other pages. */
internal class LibraryUiState {
    var folder by mutableStateOf("")
    var entries by mutableStateOf<List<LibraryEntry>?>(null)
    var scanning by mutableStateOf(false)
    var token by mutableStateOf<StopToken?>(null)
    var filter by mutableStateOf(LibraryFilter())
    /** The folder that was scanned (checked and normalised), so ticked games can be turned into full paths. */
    var scannedRoot by mutableStateOf("")
    /** Relative paths of the ticked games. */
    var ticked by mutableStateOf(setOf<String>())
    /** False shows the game list, true shows the read-only plan. */
    var showPlan by mutableStateOf(false)
}

@Composable
internal fun LibraryScreen(state: LibraryUiState, scope: CoroutineScope, defaultFolder: String, notify: (String) -> Unit, sendToTool: (DesktopTool, String, Set<String>) -> Unit) {
    var folder by state::folder
    LaunchedEffect(defaultFolder) { if (folder.isBlank()) folder = defaultFolder }
    fun scan() {
        val root = runCatching { SafeFiles.checked(Path.of(folder)) }.getOrNull()
        if (root == null || !Files.isDirectory(root)) { notify("Choose an existing ROM folder."); return }
        state.scanning = true; state.entries = null
        val stop = StopToken(); state.token = stop
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { LibraryIndex.scan(root, stop) } }
                .onSuccess { state.entries = it; state.filter = LibraryFilter(); state.ticked = emptySet(); state.scannedRoot = root.toString() }
                .onFailure { notify(if (it is WorkStopped) "Scan stopped." else it.message.orEmpty()) }
            state.scanning = false
        }
    }
    val entries = state.entries
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Library", style = MaterialTheme.typography.headlineMedium)
        Text("See every game in your ROM folder at a glance: its system, format, size and whether it is already compressed. The list is read fresh from disk each time and never saved. Nothing is changed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathField("ROM folder", folder, !state.scanning, { folder = it; state.entries = null }, onEnter = ::scan) { choosePath(true)?.let { folder = it; state.entries = null } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = folder.isNotBlank() && !state.scanning, onClick = ::scan) { Text(if (state.scanning) "Scanning…" else if (entries == null) "Scan library" else "Scan again") }
            if (state.scanning) OutlinedButton(onClick = { state.token?.cancelled = true }) { Text("Stop") }
        }
        if (state.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (entries != null && entries.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!state.showPlan, { state.showPlan = false }, label = { Text("Games") })
            FilterChip(state.showPlan, { state.showPlan = true }, label = { Text("Plan") })
        }
        if (entries != null) { if (state.showPlan && entries.isNotEmpty()) LibraryPlanView(entries, state, sendToTool) else LibraryList(entries, state, sendToTool) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.LibraryList(entries: List<LibraryEntry>, state: LibraryUiState, sendToTool: (DesktopTool, String, Set<String>) -> Unit) {
    val filter = state.filter
    val shown = remember(entries, filter) { filter.apply(entries) }
    val systems = remember(entries) { entries.map { it.system }.distinct().sortedBy { it.lowercase() } }
    val notCompressed = entries.filter { it.state == LibraryState.NotCompressed }
    if (entries.isEmpty()) { Text("No games found. Check that this is your ROM folder."); return }
    Text("${entries.size} games · ${size(entries.sumOf { it.sizeBytes })} in total · ${notCompressed.size} not compressed (${size(notCompressed.sumOf { it.sizeBytes })})", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(filter.query, { state.filter = filter.copy(query = it) }, singleLine = true, label = { Text("Search name, folder or format") }, modifier = Modifier.widthIn(min = 260.dp))
        Choice("System", filter.system, listOf<String?>(null) + systems, { it ?: "All systems" }, true) { state.filter = filter.copy(system = it) }
        Choice("Show", filter.state, listOf<LibraryState?>(null) + LibraryState.entries, { it?.label ?: "All" }, true) { state.filter = filter.copy(state = it) }
        Choice("Sort by", filter.sort, LibrarySort.entries, { it.label }, true) { state.filter = filter.copy(sort = it) }
        TextButton(onClick = { state.filter = filter.copy(descending = !filter.descending) }) { Text(if (filter.descending) "Descending ↓" else "Ascending ↑") }
    }
    val tickedGames = entries.filter { it.path in state.ticked }
    if (tickedGames.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
        FlowRow(Modifier.fillMaxWidth().padding(12.dp, 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text("${tickedGames.size} selected (${size(tickedGames.sumOf { it.sizeBytes })})", color = MaterialTheme.colorScheme.onSecondaryContainer)
            LibrarySelection.byTool(tickedGames).forEach { (tool, games) ->
                Button(onClick = { sendToTool(tool, state.scannedRoot, games.map { Path.of(state.scannedRoot).resolve(it.path).normalize().toString() }.toSet()) }) { Text("${tool.title} (${games.size})") }
            }
            if (LibrarySelection.byTool(tickedGames).isEmpty()) Text("Nothing to convert here: these games are already compressed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            TextButton(onClick = { state.ticked = emptySet() }) { Text("Clear selection") }
        }
    }
    Text(if (shown.size == entries.size) "Showing all ${shown.size}" else "Showing ${shown.size} of ${entries.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn {
            item {
                Row(Modifier.fillMaxWidth().padding(12.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val allShownTicked = shown.isNotEmpty() && shown.all { it.path in state.ticked }
                    Checkbox(allShownTicked, { on -> state.ticked = if (on) state.ticked + shown.map { it.path } else state.ticked - shown.map { it.path }.toSet() }, Modifier.size(20.dp))
                    listOf("GAME" to 4f, "SYSTEM" to 1.6f, "FORMAT" to 1f, "SIZE" to 1.2f, "STATE" to 1.6f).forEach { (label, weight) -> Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(weight)) }
                }
                HorizontalDivider()
            }
            items(shown, key = { it.path }) { game ->
                Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(game.path in state.ticked, { on -> state.ticked = if (on) state.ticked + game.path else state.ticked - game.path }, Modifier.size(20.dp))
                    Column(Modifier.weight(4f)) {
                        Text(game.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (game.path != game.name) Text(game.path.substringBeforeLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(game.system, Modifier.weight(1.6f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(game.format, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(size(game.sizeBytes), Modifier.weight(1.2f), style = MaterialTheme.typography.bodyMedium)
                    Column(Modifier.weight(1.6f)) {
                        Text(game.state.label, style = MaterialTheme.typography.bodyMedium, color = if (game.state == LibraryState.Compressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        game.suggestedTool?.let { Text("Try ${it.title}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                HorizontalDivider()
            }
            if (shown.isEmpty()) item { Text("No games match these filters.", Modifier.padding(24.dp)) }
        }
    }
}

/** The read-only plan: what is where, what could be tidied, and what could be converted. Nothing here changes any file. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.LibraryPlanView(entries: List<LibraryEntry>, state: LibraryUiState, sendToTool: (DesktopTool, String, Set<String>) -> Unit) {
    val plan = remember(entries) { LibraryPlan.build(entries) }
    fun fullPaths(games: List<LibraryEntry>) = games.map { Path.of(state.scannedRoot).resolve(it.path).normalize().toString() }.toSet()
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("This is only a plan. Mimir does not move or change anything here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            PlanCard("Convert to save space") {
                if (plan.opportunities.isEmpty()) Text("Nothing to convert: every game is already compressed or has no tool that fits.")
                plan.opportunities.forEach { op ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${op.games.size} games (${size(op.bytes)}) could go through ${op.tool.title}", Modifier.weight(1f))
                        Button(onClick = { sendToTool(op.tool, state.scannedRoot, fullPaths(op.games)) }) { Text("Open in ${op.tool.title}") }
                    }
                }
                if (plan.opportunities.isNotEmpty()) Text("How much you would save depends on the games. Use Estimate savings in the tool for a real figure.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            PlanCard("Tidy into console folders") {
                if (plan.suggestions.isEmpty() && plan.unsorted.isEmpty()) Text("Every game is already inside a folder.")
                plan.suggestions.forEach { s -> Text("${s.games.size} loose games would go in \"${s.folder}\": ${s.games.take(3).joinToString { it.name }}${if (s.games.size > 3) ", …" else ""}", style = MaterialTheme.typography.bodyMedium) }
                if (plan.unsorted.isNotEmpty()) Text("${plan.unsorted.size} loose disc images can't be sorted by file type alone (an ISO could be any console). Matching them with a DAT can tell.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            PlanCard("By console") {
                plan.systems.forEach { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(s.system, Modifier.weight(2f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${s.games} games", Modifier.weight(1f)); Text(size(s.bytes), Modifier.weight(1f))
                        Text(if (s.convertibleGames > 0) "${s.convertibleGames} convertible (${size(s.convertibleBytes)})" else "all compact", Modifier.weight(2f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); content() }
    }
}
