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
import java.nio.file.StandardCopyOption

/**
 * The DAT files you import. Mimir never ships or downloads DATs: you get them from No-Intro or Redump
 * yourself and import them here. They are copied into Mimir's own folder so the originals stay untouched.
 */
internal object DatFiles {
    class Imported(val file: Path, val catalogue: DatCatalogue)

    /** Reads every imported DAT. A damaged one is skipped instead of breaking the page. */
    fun load(directory: Path): List<Imported> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { it.toList() }
            .filter { it.fileName.toString().endsWith(".dat", true) }
            .sortedBy { it.fileName.toString().lowercase() }
            .mapNotNull { file -> runCatching { Files.newInputStream(file).use { Imported(file, DatXml.read(it, file.fileName.toString())) } }.getOrNull() }
    }

    /** Checks that [source] really is a DAT before copying it in, so a wrong file is refused with a clear message. */
    fun import(directory: Path, source: Path): DatCatalogue {
        val checked = SafeFiles.checked(source)
        require(Files.size(checked) in 1..64L * 1024 * 1024) { "Choose a DAT file smaller than 64 MiB." }
        val catalogue = Files.newInputStream(checked).use { DatXml.read(it, checked.fileName.toString()) }
        SafeFiles.privateDirectory(directory)
        val name = LibraryNaming.safeName(checked.fileName.toString().substringBeforeLast('.')) + ".dat"
        val temp = Files.createTempFile(directory, ".dat-", ".tmp")
        try { Files.copy(checked, temp, StandardCopyOption.REPLACE_EXISTING); Files.move(temp, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING) }
        finally { Files.deleteIfExists(temp) }
        return catalogue
    }
}

/** What the DAT check page remembers while you visit other pages. */
internal class DatUiState {
    var folder by mutableStateOf("")
    var dats by mutableStateOf<List<DatFiles.Imported>?>(null)
    var results by mutableStateOf<List<DatCheckRow>?>(null)
    var running by mutableStateOf(false)
    var progress by mutableStateOf<HashReport.Companion.Progress?>(null)
    var token by mutableStateOf<StopToken?>(null)
    var show by mutableStateOf<DatStatus?>(null)
    var oneGame by mutableStateOf(false)
    var missingView by mutableStateOf(false)
    var renameView by mutableStateOf(false)
    /** The folder that was checked (normalised), so renames know where the files are. */
    var root by mutableStateOf("")
    /** True lists every missing release, false only titles you have no release of. */
    var allReleases by mutableStateOf(false)
}

@Composable
internal fun DatScreen(state: DatUiState, datDirectory: Path, journal: Path, cache: HashCache, scope: CoroutineScope, prefs: Preferences, savePrefs: (Preferences) -> Unit, notify: (String) -> Unit) {
    val defaultFolder = prefs.romFolder
    var folder by state::folder
    LaunchedEffect(defaultFolder) { if (folder.isBlank()) folder = defaultFolder }
    LaunchedEffect(Unit) { if (state.dats == null) state.dats = withContext(Dispatchers.IO) { DatFiles.load(datDirectory) } }
    val dats = state.dats.orEmpty()
    fun importDat() {
        val chosen = choosePath(false, arrayOf("dat", "xml")) ?: return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DatFiles.import(datDirectory, Path.of(chosen)); DatFiles.load(datDirectory) } }
                .onSuccess { state.dats = it; state.results = null; notify("DAT imported.") }
                .onFailure { notify("Could not import this DAT: ${it.message}") }
        }
    }
    fun start() {
        val root = runCatching { SafeFiles.checked(Path.of(folder)) }.getOrNull()
        if (root == null || !Files.isDirectory(root)) { notify("Choose an existing ROM folder."); return }
        state.running = true; state.results = null; state.show = null; state.root = root.toString()
        val stop = StopToken(); state.token = stop
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DatCheck.check(HashReport.scan(root, cache, stop) { state.progress = it }.files, dats.map { it.catalogue }) } }
                .onSuccess { state.results = it }
                .onFailure { notify(if (it is WorkStopped) "Stopped. Hashes finished so far were kept in the cache." else it.message.orEmpty()) }
            state.running = false
        }
    }
    val results = state.results
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("DAT check", style = MaterialTheme.typography.headlineMedium)
        Text("Checks your ROMs against No-Intro or Redump lists (DATs) that you import. A match means the file is byte-for-byte the official release, whatever it is called. Mimir does not include or download DATs, and your files are only read, never changed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (dats.isEmpty()) "No DATs imported yet" else "${dats.size} DATs imported", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(enabled = !state.running, onClick = ::importDat) { Text("Import DAT…") }
                }
                dats.forEach { dat ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${dat.catalogue.system} · ${dat.catalogue.games.size} games" + dat.catalogue.version.takeIf { it.isNotBlank() }?.let { " · version $it" }.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        TextButton(enabled = !state.running, onClick = { runCatching { Files.deleteIfExists(dat.file) }; state.dats = dats - dat; state.results = null }) { Text("Remove") }
                    }
                }
            }
        }
        PathField("ROM folder", folder, !state.running, { folder = it; state.results = null }, onEnter = { if (dats.isNotEmpty()) start() }) { choosePath(true)?.let { folder = it; state.results = null } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = folder.isNotBlank() && dats.isNotEmpty() && !state.running, onClick = ::start) { Text(if (state.running) "Checking…" else "Check library") }
            if (state.running) OutlinedButton(onClick = { state.token?.cancelled = true }) { Text("Stop") }
        }
        if (state.running) {
            val p = state.progress
            if (p != null && p.total > 0) {
                LinearProgressIndicator(progress = { p.done.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
                Text("${p.done} of ${p.total} files · ${p.fromCache} from the cache · ${p.current}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (results != null) DatResults(results, dats.map { it.catalogue }, state, prefs, savePrefs, journal, scope, notify)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.DatResults(results: List<DatCheckRow>, catalogues: List<DatCatalogue>, state: DatUiState, prefs: Preferences, savePrefs: (Preferences) -> Unit, journal: Path, scope: CoroutineScope, notify: (String) -> Unit) {
    val counts = remember(results) { DatCheck.counts(results) }
    if (results.isEmpty()) { Text("No game files found in this folder."); return }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(state.show == null, { state.show = null }, label = { Text("All ${results.size}") })
        DatStatus.entries.forEach { status -> FilterChip(state.show == status, { state.show = if (state.show == status) null else status }, label = { Text("${status.label} ${counts.getValue(status)}") }) }
    }
    val shown = remember(results, state.show) { results.filter { state.show == null || it.status == state.show } }
    var oneGame by state::oneGame
    var missingView by state::missingView
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(oneGame, { oneGame = !oneGame; if (oneGame) { missingView = false; state.renameView = false } }, label = { Text("One game per title") })
        FilterChip(missingView, { missingView = !missingView; if (missingView) { oneGame = false; state.renameView = false } }, label = { Text("What's missing") })
        FilterChip(state.renameView, { state.renameView = !state.renameView; if (state.renameView) { oneGame = false; missingView = false } }, label = { Text("Rename to official names") })
    }
    if (state.renameView) { RenameView(results, state, journal, scope, notify); return }
    if (missingView) { MissingView(remember(results, catalogues) { DatCompleteness.compute(catalogues, results) }, state); return }
    if (oneGame) {
        var order by remember(prefs.regionOrder) { mutableStateOf(prefs.regionOrder) }
        val choices = remember(results, prefs.regionOrder) { OneGameOneRom.choose(results, OneGameOneRom.parseOrder(prefs.regionOrder)) }
        val extras = choices.filter { !it.keep }
        OutlinedTextField(order, { order = it; savePrefs(prefs.copy(regionOrder = it)) }, singleLine = true, label = { Text("Region order, best first (comma separated)") }, modifier = Modifier.fillMaxWidth())
        Text(if (extras.isEmpty()) "No duplicate titles among your verified games." else "${extras.size} extra copies (${size(extras.sumOf { it.row.size })}) of titles you already have in a better version. This is advice only: Mimir does not delete or move anything.", style = MaterialTheme.typography.bodyMedium)
        Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn {
                items(choices.filter { c -> choices.count { it.title.equals(c.title, true) } > 1 }, key = { it.row.path }) { c ->
                    Column(Modifier.fillMaxWidth().padding(12.dp, 8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(c.row.path, Modifier.weight(3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (c.keep) "Keep" else "Extra", Modifier.weight(1f), color = if (c.keep) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        Text("${c.row.gameName} · ${c.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
            }
        }
        return
    }
    Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn {
            items(shown, key = { it.path }) { row ->
                Column(Modifier.fillMaxWidth().padding(12.dp, 8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(row.path, Modifier.weight(3f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(row.status.label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodyMedium, color = if (row.status == DatStatus.Verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                    Text(if (row.gameName != null) "${row.gameName} · ${row.system}" else row.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
        }
    }
}

/** Per DAT: how many of its games you have, and the ones you don't. Only reads the check results. */
@Composable
private fun ColumnScope.MissingView(completeness: List<CatalogueCompleteness>, state: DatUiState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!state.allReleases, { state.allReleases = false }, label = { Text("Missing titles") })
        FilterChip(state.allReleases, { state.allReleases = true }, label = { Text("Every missing release") })
    }
    Text("Counts single-file games only. Multi-file discs can't be checked yet and are listed as such. Games count only after you run Check library.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn {
            completeness.forEach { c ->
                val list = if (state.allReleases) c.missing else c.missingTitles
                item(key = "head-${c.system}-${c.version}") {
                    Column(Modifier.fillMaxWidth().padding(12.dp, 10.dp)) {
                        Text(c.system, style = MaterialTheme.typography.titleSmall)
                        Text("You have ${c.have} of ${c.checkable} (${c.percentHave}%)" + (if (c.uncheckable > 0) " · ${c.uncheckable} multi-file games not checked" else "") + " · ${list.size} ${if (state.allReleases) "releases" else "titles"} missing", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(list, key = { "${c.system}-${c.version}-$it" }) { name -> Text(name, Modifier.fillMaxWidth().padding(24.dp, 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
                item(key = "end-${c.system}-${c.version}") { HorizontalDivider() }
            }
        }
    }
}

/**
 * Preview of "rename to official names". Nothing happens until you confirm, a rename never overwrites a file,
 * and the last rename can be undone from here.
 */
@Composable
private fun ColumnScope.RenameView(results: List<DatCheckRow>, state: DatUiState, journal: Path, scope: CoroutineScope, notify: (String) -> Unit) {
    val plan = remember(results) { RenamePlanner.plan(results) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var undoCount by remember { mutableStateOf(FileRenamer.journalSize(journal)) }
    Text("Gives each verified file the official name from your DAT. Only the file name changes: files stay in their folder, keep their extension, and nothing is ever overwritten or deleted. Playlists (.m3u) that mention a renamed file are not updated.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${plan.renames.size} to rename · ${plan.alreadyCorrect} already correct · ${plan.skipped.size} skipped", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Button(enabled = plan.renames.isNotEmpty() && !busy, onClick = { confirm = true }) { Text("Rename ${plan.renames.size} files…") }
        OutlinedButton(enabled = undoCount > 0 && !busy, onClick = {
            busy = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { FileRenamer.undo(journal) } }
                    .onSuccess { notify(if (it.failed.isEmpty()) "Undone: ${it.restored} files have their old names back." else "Restored ${it.restored} files. ${it.failed.size} could not be restored, for example: ${it.failed.first()}") ; state.results = null }
                    .onFailure { notify("Could not undo: ${it.message}") }
                undoCount = FileRenamer.journalSize(journal); busy = false
            }
        }) { Text("Undo last rename ($undoCount)") }
    }
    Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn {
            items(plan.renames, key = { "r-" + it.from }) { step ->
                Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp)) {
                    Text(step.from, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("→ " + step.to.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
            items(plan.skipped, key = { "s-" + it.path }) { skip ->
                Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp)) {
                    Text("Skipped: ${skip.path}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Text(skip.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Rename ${plan.renames.size} files?") },
        text = { Text("This renames files in ${state.root}. No file is overwritten or deleted, and you can undo it from this page until the next rename.") },
        confirmButton = {
            Button(onClick = {
                confirm = false; busy = true
                val root = Path.of(state.root)
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { FileRenamer.apply(root, plan, journal, java.time.Instant.now().toString(), StopToken()) } }
                        .onSuccess { notify("Renamed ${it.renamed} files." + if (it.failed.isEmpty()) "" else " ${it.failed.size} failed, for example: ${it.failed.first()}"); state.results = null }
                        .onFailure { notify("Rename stopped: ${it.message}") }
                    undoCount = FileRenamer.journalSize(journal); busy = false
                }
            }) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}
