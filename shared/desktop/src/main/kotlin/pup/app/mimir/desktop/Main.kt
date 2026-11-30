package pup.app.mimir.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.awt.Desktop
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.*
import java.io.File
import java.nio.file.*
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private val Ink = Color(0xFF7FA7FF)
private val Navy = Color(0xFF0B1024)
private val Rubik = FontFamily(Font("fonts/rubik.ttf"))
private fun DesktopTool.accent() = when (this) {
    DesktopTool.Organizer -> Color(0xFFFF8A3D); DesktopTool.Archive -> Color(0xFFFFC93C)
    DesktopTool.Chd -> Color(0xFF2DD4E6); DesktopTool.Rvz -> Color(0xFFB197FC)
    DesktopTool.Zcci -> Color(0xFFB5E853); DesktopTool.Nsz, DesktopTool.Nsp -> Color(0xFFFF83AD)
    DesktopTool.Xiso -> Color(0xFF4ADE80); DesktopTool.Patch -> Ink
}
private fun DesktopTool.icon(): ImageVector = when (this) {
    DesktopTool.Organizer -> Icons.Outlined.FolderCopy; DesktopTool.Archive -> Icons.Outlined.Inventory2
    DesktopTool.Chd -> Icons.Outlined.Album; DesktopTool.Rvz -> Icons.Outlined.Waves
    DesktopTool.Zcci -> Icons.Outlined.ViewInAr; DesktopTool.Nsz, DesktopTool.Nsp -> Icons.Outlined.SwapVert
    DesktopTool.Xiso -> Icons.Outlined.SportsEsports; DesktopTool.Patch -> Icons.Outlined.Build
}
fun main() = application {
    val appScope = rememberCoroutineScope()
    val storage = remember { AppStorage() }
    val runtime = remember { RuntimeBundle() }
    val queue = remember { WorkQueue(storage, ExecutionEngine(runtime, storage)) }
    val jobs by queue.jobs.collectAsState()
    var closeDialog by remember { mutableStateOf(false) }
    var exitWhenIdle by remember { mutableStateOf(false) }
    var dropped by remember { mutableStateOf<Path?>(null) }
    LaunchedEffect(jobs, exitWhenIdle) {
        if (exitWhenIdle && jobs.none { it.status == JobStatus.Running }) { queue.close(); exitApplication() }
    }
    Window(onCloseRequest = { if (queue.busy) closeDialog = true else { queue.close(); exitApplication() } },
        title = "Mimir — Desktop", icon = painterResource("images/mimir.png"), state = rememberWindowState(width = 1220.dp, height = 820.dp)) {
        DisposableEffect(window) {
            window.minimumSize = java.awt.Dimension(900, 620)
            val target = DropTarget(window, object : DropTargetAdapter() {
                override fun drop(event: DropTargetDropEvent) {
                    if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) { event.rejectDrop(); return }
                    event.acceptDrop(DnDConstants.ACTION_COPY)
                    val files = event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
                    dropped = (files?.firstOrNull() as? File)?.toPath(); event.dropComplete(dropped != null)
                }
            })
            onDispose { target.isActive = false }
        }
        MimirApp(storage, runtime, queue, dropped, { dropped = null })
        if (closeDialog) AlertDialog(onDismissRequest = { closeDialog = false }, title = { Text("Work is still queued") },
            text = { Text("Stay open to finish your jobs, or cancel the queue and exit after the current process has stopped.") },
            confirmButton = { TextButton(onClick = { closeDialog = false }) { Text("Stay open") } },
            dismissButton = { TextButton(onClick = { queue.stopNow(); closeDialog = false; appScope.launch { withContext(Dispatchers.IO) { queue.cancelWaiting() }; exitWhenIdle = true } }) { Text("Cancel and exit") } })
    }
}

@Composable
private fun MimirApp(storage: AppStorage, runtime: RuntimeBundle, queue: WorkQueue, dropped: Path?, consumeDrop: () -> Unit) {
    var prefs by remember { mutableStateOf(storage.loadPreferences()) }
    val dark = when (prefs.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val colors = if (dark) darkColorScheme(primary = Ink, background = Navy, surface = Color(0xFF111934),
        surfaceVariant = Color(0xFF18224A), onSurface = Color(0xFFE8EEFF), onSurfaceVariant = Color(0xFFB3BFE1), error = Color(0xFFFF7A7A))
    else lightColorScheme(primary = Color(0xFF3550C8), background = Color(0xFFE6ECF8), surface = Color(0xFFF7F9FD),
        surfaceVariant = Color(0xFFDDE5F5), onSurface = Color(0xFF0C1430), onSurfaceVariant = Color(0xFF475478))
    val typography = Typography().let { it.copy(
        displaySmall = it.displaySmall.copy(fontFamily = Rubik, fontWeight = FontWeight.Bold),
        headlineMedium = it.headlineMedium.copy(fontFamily = Rubik, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontFamily = Rubik), titleMedium = it.titleMedium.copy(fontFamily = Rubik),
        bodyLarge = it.bodyLarge.copy(fontFamily = Rubik), bodyMedium = it.bodyMedium.copy(fontFamily = Rubik),
        bodySmall = it.bodySmall.copy(fontFamily = Rubik), labelLarge = it.labelLarge.copy(fontFamily = Rubik)) }
    MaterialTheme(colorScheme = colors, typography = typography) {
        val scope = rememberCoroutineScope()
        val jobs by queue.jobs.collectAsState()
        var tool by remember { mutableStateOf(DesktopTool.Organizer) }
        var page by remember { mutableStateOf("tool") }
        var message by remember { mutableStateOf("") }
        var update by remember { mutableStateOf<AvailableUpdate?>(null) }
        val snackbar = remember { SnackbarHostState() }
        fun notify(text: String) { message = text }
        LaunchedEffect(message) { if (message.isNotBlank()) { snackbar.showSnackbar(message); message = "" } }
        LaunchedEffect(Unit) {
            storage.corruptHistory?.let { notify("Job history could not be read, so it was set aside at $it and a fresh history was started.") }
            val swept = withContext(Dispatchers.IO) { queue.sweepLeftovers() }
            if (swept > 0) notify("Removed $swept unfinished work folder(s) left by an interrupted job.")
            val journals = withContext(Dispatchers.IO) { storage.recoveryJournals() }
            if (journals.isNotEmpty()) notify("An interrupted organiser operation needs review. Recovery files: ${storage.directory}")
            if (prefs.checkUpdates) runCatching { withContext(Dispatchers.IO) { Updates.check(System.getenv("MIMIR_RELEASE_REPOSITORY") ?: "ItsRetroPup/Mimir-Desktop", prefs.skippedVersion) } }.onSuccess { update = it }
        }
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = colors.background) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                Column(Modifier.width(232.dp).fillMaxHeight().background(colors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.padding(12.dp, 12.dp, 12.dp, 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Memory, null, tint = colors.primary, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(10.dp)); Text("Mimir", style = typography.headlineMedium)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DesktopTool.entries.forEach { entry ->
                        NavigationDrawerItem(label = { Text(entry.title, maxLines = 1) }, selected = page == "tool" && tool == entry,
                            onClick = { tool = entry; page = "tool" }, icon = { Icon(entry.icon(), null, tint = if (dark) entry.accent() else colors.primary) },
                            shape = RoundedCornerShape(8.dp), modifier = Modifier.height(46.dp))
                    }
                    }
                    HorizontalDivider()
                    NavigationDrawerItem(label = { Text("Queue & history") }, selected = page == "queue", onClick = { page = "queue" }, icon = { Icon(Icons.Outlined.PlaylistPlay, null) },
                        badge = { Text(jobs.count { it.status in setOf(JobStatus.Queued, JobStatus.Running) }.toString()) })
                    NavigationDrawerItem(label = { Text("Settings & licenses") }, selected = page == "settings", onClick = { page = "settings" }, icon = { Icon(Icons.Outlined.Settings, null) })
                    Text("DESKTOP  ${Updates.VERSION}", style = typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(12.dp))
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val active = jobs.firstOrNull { it.status == JobStatus.Running }
                    if (active != null) Surface(color = colors.surfaceVariant) {
                        Column(Modifier.fillMaxWidth().clickable { page = "queue" }.padding(16.dp, 10.dp)) {
                            Text("${active.item.title} · ${active.phase}", style = typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            active.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                                ?: LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    when (page) {
                        "queue" -> QueueScreen(jobs, queue, scope, ::notify)
                        "settings" -> SettingsScreen(storage, runtime, prefs, { prefs = it; scope.launch(Dispatchers.IO) { storage.savePreferences(it) } }, ::notify)
                        else -> key(tool) { ToolScreen(tool, runtime, storage, dropped, consumeDrop, { items ->
                            scope.launch { runCatching { queue.enqueue(items) }.onSuccess { notify("Added ${items.size} jobs to the queue"); page = "queue" }.onFailure { notify(it.message.orEmpty()) } }
                        }, ::notify) }
                    }
                }
            }
        }
        update?.let { available -> AlertDialog(onDismissRequest = { update = null }, title = { Text("Mimir ${available.version} is available") },
            text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { Text(available.notes) } },
            confirmButton = { TextButton(onClick = { openUrl(available.url); update = null }) { Text("Download") } },
            dismissButton = { TextButton(onClick = { prefs = prefs.copy(skippedVersion = available.version); scope.launch(Dispatchers.IO) { storage.savePreferences(prefs) }; update = null }) { Text("Skip this version") } }) }
    }
}

@Composable
private fun ToolScreen(tool: DesktopTool, runtime: RuntimeBundle, storage: AppStorage, dropped: Path?, consumeDrop: () -> Unit,
    enqueue: (List<WorkItem>) -> Unit, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }; var output by remember { mutableStateOf("") }; var patch by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(RomArchiveFormat.Zip) }; var preset by remember { mutableStateOf(FrontendPreset.Other) }
    var system by remember { mutableStateOf(ChdSystem.PlayStation1) }; var disc by remember { mutableStateOf(ChdDiscType.Dvd) }
    var delete by remember { mutableStateOf(false) }; var overwrite by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Preview?>(null) }; var selected by remember { mutableStateOf(setOf<String>()) }
    var scanning by remember { mutableStateOf(false) }; var token by remember { mutableStateOf<StopToken?>(null) }
    var confirm by remember { mutableStateOf(false) }; var query by remember { mutableStateOf("") }; var descending by remember { mutableStateOf(false) }
    fun invalidate() { preview = null; selected = emptySet() }
    DisposableEffect(Unit) { onDispose { token?.cancelled = true } }
    LaunchedEffect(dropped) { dropped?.let { input = it.toString(); invalidate(); consumeDrop() } }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column { Text(tool.title, style = MaterialTheme.typography.headlineMedium); Spacer(Modifier.height(6.dp)); Text(tool.hint, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (preview == null || scanning) {
        PathField(if (tool == DesktopTool.Patch) "ROM file" else "ROM folder", input, !scanning, { input = it; invalidate() }) {
            choosePath(tool != DesktopTool.Patch)?.let { input = it; invalidate() }
        }
        if (tool == DesktopTool.Patch) PathField("Patch file", patch, !scanning, { patch = it; invalidate() }) {
            choosePath(false, arrayOf("ips", "ups", "bps"))?.let { patch = it; invalidate() }
        }
        if (tool != DesktopTool.Organizer) PathField("Output folder · blank keeps outputs beside originals; Xbox uses an XISO subfolder", output, !scanning, { output = it; invalidate() }) {
            choosePath(true)?.let { output = it; invalidate() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tool == DesktopTool.Archive) Choice("Archive", format, RomArchiveFormat.entries, { it.displayName }, !scanning) { format = it; invalidate() }
            if (tool == DesktopTool.Organizer) Choice("Frontend", preset, FrontendPreset.entries, { it.displayName }, !scanning) { preset = it; invalidate() }
            if (tool == DesktopTool.Chd) {
                Choice("Unlabelled folder", system, ChdSystem.entries, { it.displayName }, !scanning) { system = it; invalidate() }
                Choice("PS2 mode", disc, ChdDiscType.entries, { it.displayName }, !scanning) { disc = it; invalidate() }
            }
            if (tool in setOf(DesktopTool.Nsz, DesktopTool.Nsp)) {
                OutlinedButton(onClick = { choosePath(false)?.let { path -> scope.launch {
                    runCatching { withContext(Dispatchers.IO) { storage.importKeys(Path.of(path)) } }.onSuccess { notify("Keys imported into private storage") }.onFailure { notify(it.message.orEmpty()) }
                } } }) { Icon(Icons.Outlined.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Import prod.keys") }
            }
            Spacer(Modifier.weight(1f))
            if (scanning) OutlinedButton(onClick = { token?.cancelled = true }) { Text("Stop scan") }
            if (!scanning) Button(enabled = input.isNotBlank() && !scanning && (tool != DesktopTool.Patch || patch.isNotBlank()), onClick = {
                scanning = true; val stop = StopToken(); token = stop
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { LibraryScanner().scan(ScanOptions(tool, Path.of(input), output.takeIf { it.isNotBlank() }?.let { Path.of(it) }, format, preset, system, disc, delete, patch.takeIf { it.isNotBlank() }?.let { Path.of(it) }), stop) } }
                        .onSuccess { preview = it; selected = it.items.filter { item -> item.targetStamp == null }.map { item -> item.id }.toSet() }
                        .onFailure { notify(it.message.orEmpty()) }
                    scanning = false
                }
            }) { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (scanning) "Scanning…" else "Scan & preview") }
        }
        if (tool !in setOf(DesktopTool.Organizer, DesktopTool.Patch)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = delete, enabled = !scanning, onCheckedChange = { delete = it; invalidate() })
                Text("Delete originals after verification", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(12.dp)); Text("Off by default", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(input, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { invalidate() }) { Text("Change setup") }
            }
        }
        val unavailable = runtime.availability(tool)
        if (unavailable != null) Text(unavailable, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        val result = preview
        if (result == null) {
            Box(Modifier.weight(1f).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(tool.icon(), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Your library, ready for its next home", style = MaterialTheme.typography.titleLarge)
                    Text("Choose a folder or drop it into Mimir. Review every change before it runs.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${result.items.size} ready to review · ${result.scannedFiles} files scanned", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(query, { query = it }, label = { Text("Filter files") }, singleLine = true, modifier = Modifier.width(200.dp))
                TextButton(onClick = { descending = !descending }) { Text(if (descending) "Name ↓" else "Name ↑") }
            }
            if (tool != DesktopTool.Organizer && result.items.isNotEmpty()) Text(
                "Allow at least ${size(result.items.filter { it.id in selected }.maxOfOrNull { it.workspaceBytes } ?: 0)} free for one job${if (tool == DesktopTool.Nsp) "; NSZ expansion is checked again before decompression" else ", including verification"}.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (result.notices.isNotEmpty()) Text(result.notices.take(4).joinToString("\n") + if (result.notices.size > 4) "\n${result.notices.size - 4} more skipped files" else "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (result.items.any { it.targetStamp != null }) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(overwrite, { overwrite = it; if (!it) selected = selected - result.items.filter { item -> item.targetStamp != null }.map { item -> item.id }.toSet() })
                Text("Allow selection of existing outputs to overwrite", style = MaterialTheme.typography.bodySmall)
            }
            val visible = result.items.filter { it.title.contains(query, true) || it.target.contains(query, true) }.let { if (descending) it.sortedByDescending { item -> item.title.lowercase() } else it.sortedBy { item -> item.title.lowercase() } }
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn {
                    item { Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val selectable = visible.filter { it.targetStamp == null || overwrite }
                        Checkbox(selectable.isNotEmpty() && selectable.all { it.id in selected }, { checked -> selected = if (checked) selected + selectable.map { it.id } else selected - selectable.map { it.id }.toSet() })
                        Text("SOURCE  →  OUTPUT", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f)); Text("INPUT SIZE", style = MaterialTheme.typography.labelMedium)
                    }; HorizontalDivider() }
                    items(visible, key = { it.id }) { item ->
                        Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(item.id in selected, enabled = item.targetStamp == null || overwrite, onCheckedChange = { checked -> selected = if (checked) selected + item.id else selected - item.id })
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("→ ${item.target}", style = MaterialTheme.typography.bodySmall)
                                if (item.actions.isNotEmpty()) item.actions.forEach { action -> Text("${when (action.kind) { "mkdir" -> "Create folder"; "move" -> "Move file"; else -> "Create playlist" }}: ${action.source.takeIf { it.isNotBlank() }?.plus(" → ").orEmpty()}${action.target}", style = MaterialTheme.typography.bodySmall) }
                                if (item.targetStamp != null) Text("Existing output — overwrite confirmation required", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                item.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            }
                            Text(size(item.inputBytes), modifier = Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodySmall)
                        }; HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (visible.isEmpty()) item { Text("No matching files. Check the folder and selected tool.", modifier = Modifier.padding(24.dp)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected · Originals ${if (delete) "deleted after verification" else "kept"}", color = if (delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Button(enabled = selected.isNotEmpty() && unavailable == null && !scanning, onClick = { confirm = true }) { Text("Review & add to queue") }
            }
        }
    }
    if (confirm) {
        val items = preview!!.items.filter { it.id in selected }.map { it.copy(overwrite = overwrite && it.targetStamp != null) }
        AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Run ${items.size} ${tool.title} jobs?") },
            text = { Text("${items.count { it.overwrite }} existing outputs will be replaced. ${items.count { it.deleteSource }} jobs will delete originals after verification.\n\n${if (tool == DesktopTool.Organizer) "Files will be moved and playlists written exactly as previewed." else "Outputs will be verified before they are published."}") },
            confirmButton = { Button(onClick = { enqueue(items); confirm = false; preview = null; selected = emptySet() }) { Text("Confirm & queue") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Back to preview") } })
    }
}

@Composable
private fun PathField(label: String, value: String, enabled: Boolean, change: (String) -> Unit, browse: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value, change, enabled = enabled, label = { Text(label, maxLines = 1) }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = browse, enabled = enabled) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Browse") }
    }
}
@Composable
private fun <T> Choice(label: String, value: T, values: List<T>, title: (T) -> String, enabled: Boolean, change: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) { Text("$label: ${title(value)}"); Icon(Icons.Outlined.ArrowDropDown, null) }
        DropdownMenu(expanded, { expanded = false }) { values.forEach { item -> DropdownMenuItem(text = { Text(title(item)) }, onClick = { change(item); expanded = false }) } }
    }
}

@Composable
private fun QueueScreen(jobs: List<JobRecord>, queue: WorkQueue, scope: CoroutineScope, notify: (String) -> Unit) {
    var reset by remember { mutableStateOf(false) }
    var resetStats by remember { mutableStateOf(false) }
    val stats by queue.stats.collectAsState()
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Queue & history", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { resetStats = true }) { Text("Reset stats") }
            TextButton(onClick = { reset = true }) { Text("Clear history") }
        }
        Text("${stats.totalGames} conversions · ${size(stats.totalSpaceSavedBytes)} saved in total", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (stats.totalGames > 0) Text(DesktopTool.entries.filter { stats.usage(it.name).games > 0 }.joinToString("   ·   ") { tool ->
            val usage = stats.usage(tool.name)
            "${tool.title}: ${usage.games} games, ${size(maxOf(0L, usage.spaceSavedBytes))}"
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { scope.launch { queue.resume() } }) { Text("Resume queue") }
            OutlinedButton(onClick = { queue.stopAfterCurrent() }) { Text("Stop after current") }
            OutlinedButton(onClick = { queue.stopNow() }) { Text("Stop now") }
            TextButton(onClick = { scope.launch { queue.cancelWaiting() } }) { Text("Cancel waiting") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (jobs.isEmpty()) item { Text("Your queue is empty. Choose a tool to prepare your first job.", Modifier.padding(vertical = 40.dp)) }
            items(jobs.reversed(), key = { it.item.id }) { job -> Surface(shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(job.item.tool.icon(), null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp))
                        Text(job.item.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(job.status.name, color = if (job.status == JobStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${job.item.tool.title} · ${job.phase}", style = MaterialTheme.typography.bodySmall)
                    if (job.status == JobStatus.Running) job.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (job.message.isNotBlank()) SelectionContainerCompat(job.message)
                    if (job.status == JobStatus.Completed) {
                        Text("${size(job.item.inputBytes)} → ${size(job.outputBytes)}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { runCatching { Desktop.getDesktop().open(Path.of(job.item.target).parent.toFile()) }.onFailure { notify(it.message.orEmpty()) } }) { Text("Open output folder") }
                    }
                    if (job.status == JobStatus.Interrupted) Text("Review your files and scan again before retrying.", style = MaterialTheme.typography.bodySmall)
                }
            } }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("Clear completed history?") }, text = { Text("Your files, active jobs and lifetime stats are kept.") },
        confirmButton = { TextButton(onClick = { scope.launch { queue.clearFinished() }; reset = false }) { Text("Clear history") } }, dismissButton = { TextButton(onClick = { reset = false }) { Text("Keep history") } })
    if (resetStats) AlertDialog(onDismissRequest = { resetStats = false }, title = { Text("Reset lifetime stats?") }, text = { Text("Your files and job history are kept. Saved totals will start again from zero.") },
        confirmButton = { TextButton(onClick = { queue.resetStats(); resetStats = false }) { Text("Reset stats") } }, dismissButton = { TextButton(onClick = { resetStats = false }) { Text("Keep stats") } })
}
@Composable private fun SelectionContainerCompat(text: String) { androidx.compose.foundation.text.selection.SelectionContainer { Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }

@Composable
private fun SettingsScreen(storage: AppStorage, runtime: RuntimeBundle, prefs: Preferences, save: (Preferences) -> Unit, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope(); var license by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Settings & licenses", style = MaterialTheme.typography.headlineMedium)
        Choice("Appearance", prefs.theme, listOf("system", "light", "dark"), { it.replaceFirstChar(Char::uppercase) }, true) { save(prefs.copy(theme = it)) }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(prefs.checkUpdates, { save(prefs.copy(checkUpdates = it)) }); Spacer(Modifier.width(12.dp)); Text("Check GitHub for updates at launch") }
        OutlinedButton(onClick = { scope.launch { runCatching { withContext(Dispatchers.IO) { Updates.check(System.getenv("MIMIR_RELEASE_REPOSITORY") ?: "ItsRetroPup/Mimir-Desktop", "") } }.onSuccess { update -> if (update != null) openUrl(update.url) else notify("No newer release is available") }.onFailure { notify(it.message.orEmpty()) } } }) { Text("Check for updates") }
        HorizontalDivider(); Text("Converter backends", style = MaterialTheme.typography.titleLarge)
        DesktopTool.entries.filter { runtime.required(it).isNotEmpty() }.forEach { tool ->
            Text("${tool.title}: ${runtime.availability(tool) ?: "Installed · integrity checked before use"}", style = MaterialTheme.typography.bodyMedium)
        }
        Text("Keys: ${if (Files.isRegularFile(storage.keys)) "Imported" else "Not imported"}. Switch keys stay on this computer.")
        Text("App data: ${storage.directory}", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(); Text("Open source", style = MaterialTheme.typography.titleLarge)
        Text("Mimir by RetroPup. Desktop code is MIT licensed. Bundled converters and libraries retain their own licenses.")
        SettingsScreenResource("index.txt").lineSequence().filter { it.endsWith(".txt") }.forEach { name ->
            TextButton(onClick = { license = SettingsScreenResource(name) }) { Text(name.substringBeforeLast('.')) }
        }
    }
    license?.let { text -> AlertDialog(onDismissRequest = { license = null }, title = { Text("License") }, text = { Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodySmall) } }, confirmButton = { TextButton(onClick = { license = null }) { Text("Close") } }) }
}
private fun SettingsScreenResource(name: String): String = object {}.javaClass.getResourceAsStream("/licenses/$name")?.bufferedReader()?.use { it.readText() } ?: "License text is unavailable. See THIRD_PARTY_NOTICES.md."
private fun choosePath(directory: Boolean, extensions: Array<String>? = null): String? {
    if (!directory || System.getProperty("os.name").lowercase().contains("mac")) {
        val property = "apple.awt.fileDialogForDirectories"
        val previous = System.getProperty(property)
        if (directory) System.setProperty(property, "true")
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, if (directory) "Choose ROM folder" else "Choose file", java.awt.FileDialog.LOAD)
        return try {
            if (extensions != null) dialog.setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", true) } }
            dialog.isVisible = true
            dialog.file?.let { File(dialog.directory, it).absolutePath }
        } finally {
            dialog.dispose()
            if (directory) { if (previous == null) System.clearProperty(property) else System.setProperty(property, previous) }
        }
    }
    // AWT has no directory-only dialog on Windows/Linux; use the system Swing look and feel.
    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    val chooser = JFileChooser().apply {
        fileSelectionMode = if (directory) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY
        if (extensions != null) fileFilter = FileNameExtensionFilter(extensions.joinToString(", "), *extensions)
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
}
private fun openUrl(url: String) { runCatching { Desktop.getDesktop().browse(java.net.URI(url)) } }
internal fun size(bytes: Long): String {
    val units = listOf("B", "KiB", "MiB", "GiB", "TiB"); var n = bytes.toDouble(); var unit = 0
    while (n >= 1024 && unit < units.lastIndex) { n /= 1024; unit++ }
    return if (unit == 0) "$bytes B" else "%.1f %s".format(n, units[unit])
}
