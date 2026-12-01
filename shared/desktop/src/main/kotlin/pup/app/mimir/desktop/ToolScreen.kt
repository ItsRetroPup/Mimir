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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolScreen(tool: DesktopTool, state: ToolState, prefs: Preferences, savePrefs: (Preferences) -> Unit, runtime: RuntimeBundle, storage: AppStorage, dropped: Path?, consumeDrop: () -> Unit,
    enqueue: (List<WorkItem>) -> Unit, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    // Each of these reads and writes the matching field of [state], so the code below is unchanged.
    var input by state::input; var output by state::output; var patch by state::patch
    var format by state::format; var preset by state::preset
    var system by state::system; var disc by state::disc
    var nsz by state::nsz
    var delete by state::delete; var overwrite by state::overwrite
    var preview by state::preview; var selected by state::selected
    var scanning by state::scanning; var token by state::token
    var confirm by state::confirm; var query by state::query; var descending by state::descending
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
        if (tool != DesktopTool.Organizer && tool != DesktopTool.Verify) PathField("Output folder · blank keeps outputs beside originals; Xbox uses an XISO subfolder", output, !scanning, { output = it; invalidate() }) {
            choosePath(true)?.let { output = it; invalidate() }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (tool == DesktopTool.Archive) Choice("Archive", format, RomArchiveFormat.entries, { it.displayName }, !scanning) { format = it; invalidate() }
            if (tool == DesktopTool.Organizer) Choice("Frontend", preset, FrontendPreset.entries, { it.displayName }, !scanning) { preset = it; invalidate() }
            if (tool == DesktopTool.Chd) {
                Choice("Unlabelled folder", system, ChdSystem.entries, { it.displayName }, !scanning) { system = it; invalidate() }
                Choice("PS2 mode", disc, ChdDiscType.entries, { it.displayName }, !scanning) { disc = it; invalidate() }
            }
            if (tool == DesktopTool.Nsz) {
                Choice("Mode", nsz.mode, listOf("block", "solid"), { if (it == "block") "Block (random access)" else "Solid (smaller)" }, !scanning) { nsz = nsz.copy(mode = it); invalidate() }
                Choice("Level", nsz.level, listOf(3, 10, 18, 22), { when (it) { 3 -> "3 · fast"; 10 -> "10 · balanced"; 18 -> "18 · default"; else -> "22 · maximum" } }, !scanning) { nsz = nsz.copy(level = it); invalidate() }
                if (nsz.mode == "block") Choice("Block", nsz.blockExponent, listOf(16, 18, 20, 22, 24), { size(1L shl it) }, !scanning) { nsz = nsz.copy(blockExponent = it); invalidate() }
                Choice("Threads", nsz.threads, listOf(0, 1, 2, 4, 8), { if (it == 0) "Auto" else "$it" }, !scanning) { nsz = nsz.copy(threads = it); invalidate() }
            }
            if (tool in setOf(DesktopTool.Nsz, DesktopTool.Nsp, DesktopTool.Verify)) {
                OutlinedButton(onClick = { choosePath(false)?.let { path -> scope.launch {
                    runCatching { withContext(Dispatchers.IO) { storage.importKeys(Path.of(path)) } }.onSuccess { notify("Keys imported into private storage") }.onFailure { notify(it.message.orEmpty()) }
                } } }) { Icon(Icons.Outlined.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Import prod.keys") }
                OutlinedButton(onClick = { choosePath(false)?.let { path -> scope.launch {
                    runCatching { withContext(Dispatchers.IO) { storage.importTitleKeys(Path.of(path)) } }.onSuccess { notify("Title keys imported into private storage") }.onFailure { notify(it.message.orEmpty()) }
                } } }) { Icon(Icons.Outlined.VpnKey, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Import titlekeys.txt (optional)") }
            }
            Spacer(Modifier.weight(1f))
            if (scanning) OutlinedButton(onClick = { token?.cancelled = true }) { Text("Stop scan") }
            if (!scanning) Button(enabled = input.isNotBlank() && !scanning && (tool != DesktopTool.Patch || patch.isNotBlank()), onClick = {
                scanning = true; val stop = StopToken(); token = stop
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { LibraryScanner().scan(ScanOptions(tool, Path.of(input), output.takeIf { it.isNotBlank() }?.let { Path.of(it) }, format, preset, system, disc, delete, patch.takeIf { it.isNotBlank() }?.let { Path.of(it) }, nsz), stop) } }
                        .onSuccess { preview = it; selected = it.items.filter { item -> item.targetStamp == null }.map { item -> item.id }.toSet() }
                        .onFailure { notify(it.message.orEmpty()) }
                    scanning = false
                }
            }) { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (scanning) "Scanning…" else "Scan & preview") }
        }
        if (tool == DesktopTool.Chd) Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
            FlowRow(Modifier.fillMaxWidth().padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text("CPU use", style = MaterialTheme.typography.titleMedium)
                Choice("Cores", prefs.cpuThreads, CpuLimit.choices(), { CpuLimit.label(it) }, true) { savePrefs(prefs.copy(cpuThreads = it)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(prefs.lowPriority, { savePrefs(prefs.copy(lowPriority = it)) }); Spacer(Modifier.width(8.dp))
                    Text("Low priority (macOS and Linux)", style = MaterialTheme.typography.bodyMedium)
                }
                Text("Fewer cores and low priority keep your computer responsive while CHDMan runs. Applies to the next job.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (tool == DesktopTool.Nsz || tool == DesktopTool.Create) Row(verticalAlignment = Alignment.CenterVertically) {
            if (tool == DesktopTool.Nsz) {
                Checkbox(nsz.longDistance, { nsz = nsz.copy(longDistance = it); invalidate() }, enabled = !scanning)
                Text("Long-distance matching (smaller, uses more memory)", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(24.dp))
            }
            Checkbox(nsz.fixPadding, { nsz = nsz.copy(fixPadding = it); invalidate() }, enabled = !scanning)
            Text("Fix padding (nxdumptool / no-intro standard)", style = MaterialTheme.typography.bodyMedium)
        }
        if (tool !in setOf(DesktopTool.Organizer, DesktopTool.Patch, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create)) {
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
            if (tool != DesktopTool.Organizer && tool != DesktopTool.Verify && result.items.isNotEmpty()) Text(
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
                                if (item.tool != DesktopTool.Verify) Text("→ ${item.target}", style = MaterialTheme.typography.bodySmall)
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
            text = { Text(if (tool == DesktopTool.Verify) "Packages are only read to check them. Nothing is written, moved or deleted." else "${items.count { it.overwrite }} existing outputs will be replaced. ${items.count { it.deleteSource }} jobs will delete originals after verification.\n\n${if (tool == DesktopTool.Organizer) "Files will be moved and playlists written exactly as previewed." else "Outputs will be verified before they are published."}") },
            confirmButton = { Button(onClick = { enqueue(items); confirm = false; preview = null; selected = emptySet() }) { Text("Confirm & queue") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Back to preview") } })
    }
}

@Composable
internal fun PathField(label: String, value: String, enabled: Boolean, change: (String) -> Unit, browse: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value, change, enabled = enabled, label = { Text(label, maxLines = 1) }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = browse, enabled = enabled) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Browse") }
    }
}
@Composable
internal fun <T> Choice(label: String, value: T, values: List<T>, title: (T) -> String, enabled: Boolean, change: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) { Text("$label: ${title(value)}"); Icon(Icons.Outlined.ArrowDropDown, null) }
        DropdownMenu(expanded, { expanded = false }) { values.forEach { item -> DropdownMenuItem(text = { Text(title(item)) }, onClick = { change(item); expanded = false }) } }
    }
}
