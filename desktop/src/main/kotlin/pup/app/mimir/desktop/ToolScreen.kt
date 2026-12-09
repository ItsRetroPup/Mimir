@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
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

@Composable
internal fun ToolScreen(tool: DesktopTool, state: ToolState, prefs: Preferences, savePrefs: (Preferences) -> Unit, runtime: RuntimeBundle, storage: AppStorage, dropped: Path?, consumeDrop: () -> Unit,
    enqueue: (List<WorkItem>) -> Unit, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    // Each of these reads and writes the matching field of [state], so the code below is unchanged.
    var input by state::input; var output by state::output; var patch by state::patch
    var format by state::format; var preset by state::preset; var replacePlaylists by state::replacePlaylists
    var system by state::system; var disc by state::disc
    var nsz by state::nsz
    var delete by state::delete; var overwrite by state::overwrite
    var preview by state::preview; var selected by state::selected
    var scanning by state::scanning; var token by state::token
    var confirm by state::confirm; var query by state::query; var descending by state::descending
    var moreOptions by remember { mutableStateOf(false) }
    var expandedIds by remember { mutableStateOf(setOf<String>()) }
    var keyTick by remember { mutableStateOf(0) }
    fun invalidate() { preview = null; selected = emptySet(); state.estimate = null }
    DisposableEffect(Unit) { onDispose { token?.cancelled = true } }
    LaunchedEffect(dropped) { dropped?.let { input = it.toString(); state.only = null; invalidate(); consumeDrop() } }
    val guide = tool.guide()
    val needsKeys = tool in setOf(DesktopTool.Nsz, DesktopTool.Nsp, DesktopTool.Verify, DesktopTool.Extract)
    val hasKeys = remember(keyTick) { Files.isRegularFile(storage.keys) }
    val canScan = input.isNotBlank() && !scanning && (tool != DesktopTool.Patch || patch.isNotBlank())
    fun scan() {
        if (!canScan) return
        scanning = true; val stop = StopToken(); token = stop
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { LibraryScanner().scan(ScanOptions(tool, Path.of(input), output.takeIf { it.isNotBlank() }?.let { Path.of(it) }, format, preset, system, disc, delete, patch.takeIf { it.isNotBlank() }?.let { Path.of(it) }, nsz, replacePlaylists, prefs.conflictPolicy, prefs.outputTemplate, state.only), stop) } }
                .onSuccess {
                    preview = it
                    // Overwrite policy ticks everything and allows replacing; Ask leaves existing outputs unticked.
                    overwrite = prefs.conflictPolicy == ConflictPolicy.Overwrite
                    selected = it.items.filter { item -> item.targetStamp == null || overwrite }.map { item -> item.id }.toSet()
                }
                .onFailure { notify(it.message.orEmpty()) }
            scanning = false
        }
    }
    val unavailable = runtime.availability(tool)
    // Opened from the Library with games ticked: scan straight away so the preview is ready.
    LaunchedEffect(state.autoScan) { if (state.autoScan) { state.autoScan = false; scan() } }
    val result = preview
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(tool.icon(), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
            Column { Text(tool.title, style = MaterialTheme.typography.headlineMedium); Text(tool.hint, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (result == null || scanning) {
        // The setup area scrolls, so nothing is cut off in a small window.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PathField(if (tool == DesktopTool.Patch) "ROM file" else "ROM folder", input, !scanning, { input = it; state.only = null; invalidate() }, onEnter = ::scan) {
            choosePath(tool != DesktopTool.Patch)?.let { input = it; state.only = null; invalidate() }
        }
        if (tool == DesktopTool.Patch) PathField("Patch file", patch, !scanning, { patch = it; invalidate() }, onEnter = ::scan) {
            choosePath(false, arrayOf("ips", "ups", "bps"))?.let { patch = it; invalidate() }
        }
        state.only?.let { only ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Limited to the ${only.size} ${if (only.size == 1) "game" else "games"} you chose in the Library.", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSecondaryContainer)
                    TextButton(enabled = !scanning, onClick = { state.only = null; invalidate() }) { Text("Use the whole folder") }
                }
            }
        }
        if (tool != DesktopTool.Organizer && tool != DesktopTool.Verify) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PathField("Output folder (optional)", output, !scanning, { output = it; invalidate() }) {
                choosePath(true)?.let { output = it; invalidate() }
            }
            Text(guide.outputHelp, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (tool.usesOutputTemplate) OutputTemplateField(prefs.outputTemplate, !scanning) { savePrefs(prefs.copy(outputTemplate = it)); invalidate() }
        if (needsKeys && !hasKeys) Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Switch keys needed", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                Text("Import your prod.keys to work with Switch packages. They are checked, then kept in Mimir's private folder on this computer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { choosePath(false)?.let { path -> scope.launch {
                        runCatching { withContext(Dispatchers.IO) { storage.importKeys(Path.of(path)) } }.onSuccess { keyTick++; notify("Keys imported into private storage") }.onFailure { notify(it.message.orEmpty()) }
                    } } }) { Icon(Icons.Outlined.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Import prod.keys") }
                    OutlinedButton(onClick = { choosePath(false)?.let { path -> scope.launch {
                        runCatching { withContext(Dispatchers.IO) { storage.importTitleKeys(Path.of(path)) } }.onSuccess { notify("Title keys imported into private storage") }.onFailure { notify(it.message.orEmpty()) }
                    } } }) { Icon(Icons.Outlined.VpnKey, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Import titlekeys.txt (optional)") }
                }
            }
        }
        if (tool == DesktopTool.Organizer) LayoutCards(preset, !scanning) { preset = it; invalidate() }
        if (tool == DesktopTool.Organizer) Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(replacePlaylists, { replacePlaylists = it; invalidate() }, enabled = !scanning)
                Text("Also reorganise games that already have a playlist", style = MaterialTheme.typography.bodyMedium)
            }
            Text("Moves their discs into the layout above and writes a fresh playlist. The old playlist is only removed once everything else worked. Playlists that list other files are left alone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (tool == DesktopTool.Archive) Choice("Archive", format, RomArchiveFormat.entries, { it.displayName }, !scanning) { format = it; invalidate() }
            if (tool == DesktopTool.Chd) {
                Choice("Assume system", system, ChdSystem.entries, { it.displayName }, !scanning) { system = it; invalidate() }
                Choice("PS2 disc type", disc, ChdDiscType.entries, { it.displayName }, !scanning) { disc = it; invalidate() }
            }
            if (tool == DesktopTool.Nsz) Choice("Compression", nsz.preset(), NszPreset.entries, { it.label }, !scanning) { picked ->
                if (picked != NszPreset.Custom) { nsz = nsz.copy(mode = picked.mode, level = picked.level); invalidate() }
            }
        }
        if (tool != DesktopTool.Organizer && tool != DesktopTool.Verify) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Choice("If the output already exists", prefs.conflictPolicy, ConflictPolicy.entries, { it.label }, !scanning) { savePrefs(prefs.copy(conflictPolicy = it)); invalidate() }
            Text(prefs.conflictPolicy.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (tool == DesktopTool.Chd) Text("When a folder name doesn't say which system it is, Mimir assumes the one above. PS2 discs can be CDs or DVDs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tool == DesktopTool.Nsz) Text(nsz.preset().description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tool.inChdTools) Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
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
        val hasMore = tool == DesktopTool.Nsz || tool == DesktopTool.Create
        if (hasMore) {
            TextButton(onClick = { moreOptions = !moreOptions }) {
                Icon(if (moreOptions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null); Spacer(Modifier.width(6.dp)); Text(if (moreOptions) "Fewer options" else "More options")
            }
            if (moreOptions) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tool == DesktopTool.Nsz) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Choice("Mode", nsz.mode, listOf("block", "solid"), { if (it == "block") "Block (random access)" else "Solid (smaller)" }, !scanning) { nsz = nsz.copy(mode = it); invalidate() }
                    Choice("Level", nsz.level, listOf(3, 10, 18, 22), { when (it) { 3 -> "3 · fast"; 10 -> "10 · balanced"; 18 -> "18 · default"; else -> "22 · maximum" } }, !scanning) { nsz = nsz.copy(level = it); invalidate() }
                    if (nsz.mode == "block") Choice("Block", nsz.blockExponent, listOf(16, 18, 20, 22, 24), { size(1L shl it) }, !scanning) { nsz = nsz.copy(blockExponent = it); invalidate() }
                    Choice("Threads", nsz.threads, listOf(0, 1, 2, 4, 8), { if (it == 0) "Auto" else "$it" }, !scanning) { nsz = nsz.copy(threads = it); invalidate() }
                }
                if (tool == DesktopTool.Nsz) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(nsz.longDistance, { nsz = nsz.copy(longDistance = it); invalidate() }, enabled = !scanning)
                    Text("Long-distance matching (smaller, uses more memory)", style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(nsz.fixPadding, { nsz = nsz.copy(fixPadding = it); invalidate() }, enabled = !scanning)
                    Text("Fix padding (nxdumptool / no-intro standard)", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (tool !in setOf(DesktopTool.Organizer, DesktopTool.Patch, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create, DesktopTool.ChdExtract, DesktopTool.ChdMerge)) {
            Surface(color = if (delete) MaterialTheme.colorScheme.errorContainer else Color.Transparent, shape = RoundedCornerShape(10.dp)) {
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = delete, enabled = !scanning, onCheckedChange = { delete = it; invalidate() })
                    Text("Delete originals after verification", style = MaterialTheme.typography.bodyMedium, color = if (delete) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(12.dp)); Text(if (delete) "Originals will be removed once the new file is verified" else "Off by default", style = MaterialTheme.typography.bodySmall, color = if (delete) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (unavailable != null) Text(unavailable, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = canScan, onClick = ::scan) { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (scanning) "Scanning…" else "Scan & preview") }
            if (scanning) OutlinedButton(onClick = { token?.cancelled = true }) { Text("Stop scan") }
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Surface(Modifier.fillMaxWidth().heightIn(min = 140.dp), shape = RoundedCornerShape(12.dp), color = Color.Transparent, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Icon(tool.icon(), null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(guide.headline, style = MaterialTheme.typography.titleLarge)
                    Text(guide.detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Choose a folder or drop it into Mimir. You review every change before anything runs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(input, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.MiddleEllipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { invalidate() }) { Text("Change setup") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${result.items.size} ready to review · ${result.scannedFiles} files scanned", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(query, { query = it }, label = { Text("Filter files") }, singleLine = true, modifier = Modifier.width(200.dp))
                TextButton(onClick = { descending = !descending }) { Text(if (descending) "Name ↓" else "Name ↑") }
            }
            if (tool != DesktopTool.Organizer && tool != DesktopTool.Verify && result.items.isNotEmpty()) Text(
                "Free space needed: about ${size(result.items.filter { it.id in selected }.maxOfOrNull { it.workspaceBytes } ?: 0)} for one job${if (tool == DesktopTool.Nsp) "; NSZ expansion is checked again before decompression" else ", including verification"}.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tool.savesSpace && tool != DesktopTool.Organizer && tool != DesktopTool.Verify && selected.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(enabled = !state.estimating && unavailable == null, onClick = {
                    val chosen = result.items.filter { it.id in selected }
                    val samples = SavingsSampler.pick(chosen)
                    if (samples.isEmpty()) state.estimate = "No game here is small enough to use as a sample (the limit is ${size(SavingsSampler.MAX_SAMPLE_BYTES)})."
                    else {
                        state.estimating = true; state.estimate = null
                        val stop = StopToken(); state.estimateToken = stop
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { SavingsSampler.run(samples, ExecutionEngine(runtime, storage), storage.directory.resolve("estimate-tmp"), stop) } }
                                .onSuccess { (points, problems) ->
                                    state.estimate = SavingsEstimate.from(points, chosen.sumOf { it.inputBytes })?.describe()
                                        ?: "Could not estimate: ${problems.firstOrNull() ?: "no sample finished"}"
                                }
                                .onFailure { state.estimate = if (it is WorkStopped) "Estimate stopped." else "Could not estimate: ${it.message}" }
                            state.estimating = false
                        }
                    }
                }) { Text(if (state.estimating) "Estimating…" else "Estimate savings") }
                if (state.estimating) OutlinedButton(onClick = { state.estimateToken?.cancelled = true }) { Text("Stop") }
                Text(state.estimate ?: "Converts up to 3 sample games into a scratch folder to guess the total. Nothing is kept.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
            if (result.notices.isNotEmpty()) Text(result.notices.take(4).joinToString("\n") + if (result.notices.size > 4) "\n${result.notices.size - 4} more skipped files" else "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (prefs.conflictPolicy == ConflictPolicy.Ask && result.items.any { it.targetStamp != null }) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(overwrite, { overwrite = it; if (!it) selected = selected - result.items.filter { item -> item.targetStamp != null }.map { item -> item.id }.toSet() })
                Text("Allow selection of existing outputs to overwrite", style = MaterialTheme.typography.bodyMedium)
            }
            val visible = result.items.filter { it.title.contains(query, true) || it.target.contains(query, true) }.let { if (descending) it.sortedByDescending { item -> item.title.lowercase() } else it.sortedBy { item -> item.title.lowercase() } }
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn {
                    item { Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val selectable = visible.filter { it.targetStamp == null || overwrite }
                        Checkbox(selectable.isNotEmpty() && selectable.all { it.id in selected }, { checked -> selected = if (checked) selected + selectable.map { it.id } else selected - selectable.map { it.id }.toSet() })
                        Text(if (tool == DesktopTool.Verify) "GAME" else "GAME  →  OUTPUT", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f)); Text("SIZE", style = MaterialTheme.typography.labelMedium)
                    }; HorizontalDivider() }
                    items(visible, key = { it.id }) { item -> ReviewRow(item, item.id in selected, overwrite, item.id in expandedIds,
                        { checked -> selected = if (checked) selected + item.id else selected - item.id },
                        { expandedIds = if (item.id in expandedIds) expandedIds - item.id else expandedIds + item.id }) }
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

/** One game in the review table: two lines by default, with the full detail one click away. */
@Composable
private fun ReviewRow(item: WorkItem, isSelected: Boolean, overwrite: Boolean, expanded: Boolean, select: (Boolean) -> Unit, toggle: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(isSelected, enabled = item.targetStamp == null || overwrite, onCheckedChange = select)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.tool != DesktopTool.Verify) PathLine("→ ${item.target}", item.target, muted)
                else PathLine(item.source, item.source, muted)
                if (item.targetStamp != null) Text(if (overwrite) "Already exists. It will be replaced." else "Already exists. Replacing it needs the overwrite option.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                item.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (item.actions.isNotEmpty()) TextButton(onClick = toggle, contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) "Hide ${item.actions.size} changes" else "Show ${item.actions.size} changes", style = MaterialTheme.typography.bodySmall)
                }
                if (expanded) item.actions.forEach { action ->
                    Text("${when { action.kind == "mkdir" -> "Create folder"; action.kind == "discard" -> "Remove the old playlist (kept until the job succeeds)"; action.kind == "move" && action.target.endsWith(".mimir-old") -> "Set the old playlist aside"; action.kind == "move" -> "Move file"; else -> "Create playlist" }}: ${action.source.takeIf { it.isNotBlank() }?.let { File(it).name + " → " }.orEmpty()}${File(action.target).name}",
                        style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
            }
            Text(size(item.inputBytes), modifier = Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** A long path squeezed to one line (middle cut out), with the full path in a tooltip. */
@Composable
private fun PathLine(text: String, fullPath: String, color: Color) {
    TooltipArea(tooltip = { Surface(shape = RoundedCornerShape(6.dp), tonalElevation = 4.dp, shadowElevation = 4.dp) { Text(fullPath, Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall) } }) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
    }
}

@Composable
internal fun PathField(label: String, value: String, enabled: Boolean, change: (String) -> Unit, onEnter: (() -> Unit)? = null, browse: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value, change, enabled = enabled, label = { Text(label, maxLines = 1) }, singleLine = true,
            modifier = Modifier.weight(1f).onPreviewKeyEvent { event ->
                if (onEnter != null && event.type == KeyEventType.KeyDown && event.key == Key.Enter) { onEnter(); true } else false
            })
        OutlinedButton(onClick = browse, enabled = enabled) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Browse") }
    }
}
@Composable
internal fun <T> Choice(label: String, value: T, values: List<T>, title: (T) -> String, enabled: Boolean, change: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        // Screen readers hear "Level, 18 · default" as a drop-down, not two unrelated texts.
        OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.semantics { role = Role.DropdownList; contentDescription = label; stateDescription = title(value) }) {
            Text("$label: ${title(value)}"); Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(expanded, { expanded = false }) { values.forEach { item -> DropdownMenuItem(text = { Text(title(item)) }, onClick = { change(item); expanded = false }) } }
    }
}

/** The output-path pattern box, with ready-made examples to pick from. Blank means each tool's usual place. */
@Composable
internal fun OutputTemplateField(value: String, enabled: Boolean, change: (String) -> Unit) {
    val problem = OutputTemplate.problem(value)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(value, change, enabled = enabled, singleLine = true, isError = problem != null, label = { Text("Output path pattern (optional)", maxLines = 1) }, modifier = Modifier.weight(1f))
            Choice("Examples", null as String?, listOf<String?>(null) + OutputTemplate.examples.map { it.second }, { p -> if (p == null) "Pick an example" else OutputTemplate.examples.first { it.second == p }.first }, enabled) { it?.let(change) }
        }
        Text(problem ?: "Say where each file goes, using {name}, {ext}, {folder} and {relative} (the original's subfolders). Blank keeps the usual place. Patterns stay inside the output folder.",
            style = MaterialTheme.typography.bodySmall, color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
