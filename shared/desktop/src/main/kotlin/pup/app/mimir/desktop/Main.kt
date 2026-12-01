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
        val toolStates = remember { DesktopTool.entries.associateWith { ToolState() } }
        var page by remember { mutableStateOf("tool") }
        // Start each tool in the ROM folder chosen in the wizard or Settings, unless the user already typed something.
        LaunchedEffect(prefs.romFolder) {
            if (prefs.romFolder.isNotBlank()) toolStates.forEach { (t, state) -> if (t != DesktopTool.Patch && state.input.isBlank()) state.input = prefs.romFolder }
        }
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
            if (!prefs.onboarded) Box(Modifier.fillMaxSize().padding(padding)) {
                OnboardingWizard(storage, prefs, dark, { prefs = it; scope.launch(Dispatchers.IO) { storage.savePreferences(it) } }, ::notify)
            } else Row(Modifier.fillMaxSize().padding(padding)) {
                Column(Modifier.width(232.dp).fillMaxHeight().background(colors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.padding(12.dp, 12.dp, 12.dp, 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(if (dark) "images/mimir-light.png" else "images/mimir-dark.png"), "Mimir logo", Modifier.size(36.dp))
                        Spacer(Modifier.width(10.dp)); Text("Mimir", style = typography.headlineMedium)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DesktopTool.entries.forEach { entry ->
                        if (entry.inSwitchTools && entry != DesktopTool.Nsz) return@forEach // shown as a tab inside Switch Tools
                        val isSwitch = entry == DesktopTool.Nsz
                        NavigationDrawerItem(label = { Text(if (isSwitch) "Switch Tools" else entry.title, maxLines = 1) },
                            selected = page == "tool" && (if (isSwitch) tool.inSwitchTools else tool == entry),
                            onClick = { if (!(isSwitch && tool.inSwitchTools)) tool = entry; page = "tool" }, icon = { Icon(entry.icon(), null, tint = if (dark) entry.accent() else colors.primary) },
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
                        else -> Column(Modifier.fillMaxSize()) {
                          if (tool.inSwitchTools) SwitchToolsTabs(tool) { tool = it }
                          Box(Modifier.weight(1f)) { key(tool) { ToolScreen(tool, toolStates.getValue(tool), prefs, { prefs = it; scope.launch(Dispatchers.IO) { storage.savePreferences(it) } }, runtime, storage, dropped, consumeDrop, { items ->
                            scope.launch { runCatching { queue.enqueue(items) }.onSuccess { notify("Added ${items.size} jobs to the queue"); page = "queue" }.onFailure { notify(it.message.orEmpty()) } }
                        }, ::notify) } }
                        }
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
