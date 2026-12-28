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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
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
        if (closeDialog) AlertDialog(onDismissRequest = { }, title = { Text("Work is still queued") },
            text = { Text("Stay open to let your jobs finish. Cancel and exit stops the running job and drops the waiting ones. Your original files are kept either way.") },
            confirmButton = { TextButton(onClick = { closeDialog = false }) { Text("Stay open") } },
            dismissButton = { TextButton(onClick = { queue.stopNow(); closeDialog = false; appScope.launch { withContext(Dispatchers.IO) { queue.cancelWaiting() }; exitWhenIdle = true } }) { Text("Cancel and exit") } })
    }
}

@Composable
private fun MimirApp(storage: AppStorage, runtime: RuntimeBundle, queue: WorkQueue, dropped: Path?, consumeDrop: () -> Unit) {
    var prefs by remember { mutableStateOf(storage.loadPreferences()) }
    val dark = when (prefs.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val colors = mimirColorScheme(dark)
    val typography = mimirTypography()
    MaterialTheme(colorScheme = colors, typography = typography) {
        val scope = rememberCoroutineScope()
        val jobs by queue.jobs.collectAsState()
        var tool by remember { mutableStateOf(DesktopTool.Organizer) }
        val toolStates = remember { DesktopTool.entries.associateWith { ToolState() } }
        var page by remember { mutableStateOf("tool") }
        val hashState = remember { HashState() }
        val vitaState = remember { ShortcutState(ShortcutKind.Vita) }
        val ps4State = remember { ShortcutState(ShortcutKind.Ps4) }
        val libraryState = remember { LibraryUiState() }
        val datState = remember { DatUiState() }
        val healthState = remember { HealthUiState() }
        val inspectorState = remember { InspectorUiState() }
        val sdState = remember { SdSafeUiState() }
        val hashCache = remember { HashCache(storage.hashCachePath) }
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
            if (prefs.checkUpdates) runCatching { withContext(Dispatchers.IO) { Updates.check(System.getenv("MIMIR_RELEASE_REPOSITORY") ?: "ItsRetroPup/Mimir", prefs.skippedVersion) } }.onSuccess { update = it }
        }
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = colors.background) { padding ->
            if (!prefs.onboarded) Box(Modifier.fillMaxSize().padding(padding)) {
                OnboardingWizard(storage, prefs, dark, { prefs = it; scope.launch(Dispatchers.IO) { storage.savePreferences(it) } }, ::notify)
            } else {
                // Everything a keyboard user needs: Ctrl/Cmd + 1..9 jumps to the tool at that position in the sidebar.
                val navTools = DesktopTool.entries.filter { it.navEntry == it }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                fun openTool(entry: DesktopTool) { if (tool.navEntry != entry) tool = entry; page = "tool" }
                val saveEverywhere: (Preferences) -> Unit = { prefs = it; scope.launch(Dispatchers.IO) { storage.savePreferences(it) } }
                BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                // Give the content more room in a narrow window.
                val sidebarWidth = if (maxWidth < 1000.dp) 200.dp else 232.dp
                Row(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { event ->
                    val number = digitOf(event.key)
                    if (event.type == KeyEventType.KeyDown && (event.isCtrlPressed || event.isMetaPressed) && number != null && number <= navTools.size) { openTool(navTools[number - 1]); true } else false
                }) {
                Column(Modifier.width(sidebarWidth).fillMaxHeight().background(colors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.padding(12.dp, 12.dp, 12.dp, 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(if (dark) "images/mimir-light.png" else "images/mimir-dark.png"), "Mimir logo", Modifier.size(36.dp))
                        Spacer(Modifier.width(10.dp)); Text("Mimir", style = typography.headlineMedium)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    navTools.forEach { entry ->
                        val isSwitch = entry == DesktopTool.Nsz
                        val tint = entry.accentFor(dark)
                        NavigationDrawerItem(label = { Text(if (isSwitch) "Switch Tools" else entry.title, maxLines = 1) },
                            selected = page == "tool" && tool.navEntry == entry,
                            onClick = { openTool(entry) }, icon = { Icon(entry.icon(), null) },
                            colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = tint.copy(alpha = 0.18f), selectedIconColor = tint, unselectedIconColor = tint, selectedTextColor = colors.onSurface),
                            shape = RoundedCornerShape(8.dp), modifier = Modifier.height(46.dp))
                    }
                    }
                    HorizontalDivider()
                    NavigationDrawerItem(label = { Text("Library") }, selected = page == "library", onClick = { page = "library" }, icon = { Icon(Icons.Outlined.VideoLibrary, null) })
                    NavigationDrawerItem(label = { Text("SD card names") }, selected = page == "sdnames", onClick = { page = "sdnames" }, icon = { Icon(Icons.Outlined.SdCard, null) })
                    NavigationDrawerItem(label = { Text("File inspector") }, selected = page == "inspector", onClick = { page = "inspector" }, icon = { Icon(Icons.Outlined.Search, null) })
                    NavigationDrawerItem(label = { Text("Health check") }, selected = page == "health", onClick = { page = "health" }, icon = { Icon(Icons.Outlined.HealthAndSafety, null) })
                    NavigationDrawerItem(label = { Text("DAT check") }, selected = page == "dats", onClick = { page = "dats" }, icon = { Icon(Icons.Outlined.VerifiedUser, null) })
                    NavigationDrawerItem(label = { Text("Hash report") }, selected = page == "hashes", onClick = { page = "hashes" }, icon = { Icon(Icons.Outlined.Tag, null) })
                    NavigationDrawerItem(label = { Text("Vita shortcuts") }, selected = page == "vita", onClick = { page = "vita" }, icon = { Icon(Icons.Outlined.SportsEsports, null) })
                    NavigationDrawerItem(label = { Text("PS4 shortcuts") }, selected = page == "ps4", onClick = { page = "ps4" }, icon = { Icon(Icons.Outlined.SportsEsports, null) })
                    NavigationDrawerItem(label = { Text("Queue & history") }, selected = page == "queue", onClick = { page = "queue" }, icon = { Icon(Icons.Outlined.PlaylistPlay, null) },
                        badge = { Text(jobs.count { it.status in setOf(JobStatus.Queued, JobStatus.Running) }.toString()) })
                    NavigationDrawerItem(label = { Text("Settings & licenses") }, selected = page == "settings", onClick = { page = "settings" }, icon = { Icon(Icons.Outlined.Settings, null) })
                    Text(Updates.VERSION, style = typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(12.dp))
                }
                ToolTheme(if (page == "tool") tool else null, dark) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val active = jobs.firstOrNull { it.status == JobStatus.Running }
                    if (active != null) Surface(color = colors.surfaceVariant) {
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show the queue") { page = "queue" }.padding(16.dp, 10.dp)) {
                            Text("${active.item.title} · ${active.phase}${active.progress?.let { " · ${(it * 100).toInt()}%" }.orEmpty()}", style = typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            active.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                                ?: LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    when (page) {
                        "queue" -> QueueScreen(jobs, queue, scope, ::notify)
                        "library" -> LibraryScreen(libraryState, scope, prefs.romFolder, ::notify) { target, folder, only ->
                            // Open the tool on the same folder, limited to the ticked games, and scan straight away.
                            toolStates.getValue(target).apply { input = folder; this.only = only; preview = null; selected = emptySet(); autoScan = true }
                            tool = target; page = "tool"
                        }
                        "sdnames" -> SdSafeScreen(sdState, storage.renameJournalPath, scope, prefs.romFolder, ::notify)
                        "inspector" -> InspectorScreen(inspectorState, scope, ::notify)
                        "health" -> HealthScreen(healthState, scope, prefs.romFolder, ::notify)
                        "dats" -> DatScreen(datState, storage.datDirectory, storage.renameJournalPath, hashCache, scope, prefs, saveEverywhere, ::notify)
                        "vita" -> ShortcutScreen(vitaState, scope, prefs.romFolder, ::notify)
                        "ps4" -> ShortcutScreen(ps4State, scope, prefs.romFolder, ::notify)
                        "hashes" -> HashScreen(hashState, hashCache, scope, prefs.romFolder, ::notify)
                        "settings" -> SettingsScreen(storage, runtime, prefs, saveEverywhere, ::notify)
                        else -> Column(Modifier.fillMaxSize()) {
                          if (tool.inSwitchTools) SwitchToolsTabs(tool) { tool = it }
                          if (tool.inChdTools) ChdToolsTabs(tool) { tool = it }
                          if (tool.inRvzTools) RvzToolsTabs(tool) { tool = it }
                          Box(Modifier.weight(1f)) { key(tool) { ToolScreen(tool, toolStates.getValue(tool), prefs, saveEverywhere, runtime, storage, dropped, consumeDrop, { items ->
                            scope.launch { runCatching { queue.enqueue(items) }.onSuccess { notify("Added ${items.size} jobs to the queue"); page = "queue" }.onFailure { notify(it.message.orEmpty()) } }
                        }, ::notify) } }
                        }
                    }
                }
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

private fun digitOf(key: Key): Int? = when (key) {
    Key.One -> 1; Key.Two -> 2; Key.Three -> 3; Key.Four -> 4; Key.Five -> 5; Key.Six -> 6; Key.Seven -> 7; Key.Eight -> 8; Key.Nine -> 9
    else -> null
}
