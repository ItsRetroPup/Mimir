package pup.app.mimir.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import pup.app.mimir.R

@Composable
internal fun LibraryScreen(contentFocus: FocusRequester, modifier: Modifier = Modifier, model: LibraryViewModel = viewModel()) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf(false) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::setFolder) }
    val datPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importDat) }
    val datFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::importDatFolder) }
    val palette = LocalMimirPalette.current
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SetupPanel {
            Text(state.folder?.let { Uri.decode(it.lastPathSegment) } ?: "Choose your ROM library folder", color = palette.text)
            InkButton(onClick = { folderPicker.launch(state.folder) }, enabled = !state.busy, modifier = Modifier.focusRequester(contentFocus)) { Text("Choose ROM folder") }
            LibraryToggle("Sort into system folders", state.sort, !state.busy) { model.configure(sort = it) }
            if (state.sort) LibraryToggle("Use ES-DE folder names (off: generic system names)", state.esDe, !state.busy) { model.configure(esDe = it) }
            LibraryToggle("Deep scan CHD and RVZ", state.deep, !state.busy) { model.configure(deep = it) }
            if (state.deep) Text("Reconstructs one disc at a time in internal storage. This can take several minutes per disc. Temporary space is checked before each disc; original containers are kept.", color = palette.textMuted)
        }
        Text("No-Intro and Redump DATs", style = MaterialTheme.typography.titleLarge, color = palette.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { datPicker.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text("Import DAT / ZIP") }
            OutlinedButton(onClick = { sources = true }, enabled = !state.busy) { Text("Download DATs") }
        }
        OutlinedButton(onClick = { datFolderPicker.launch(null) }, enabled = !state.busy) { Text("Import DATs from a folder") }
        if (state.dats.isEmpty()) Text("Import or download a system DAT to identify and rename its games. Files are matched by content, not their current names.", color = palette.textMuted)
        state.dats.forEach { dat ->
            DataRow {
                Column(Modifier.weight(1f)) {
                    Text(dat.catalogue.system, color = palette.text)
                    Text("${dat.catalogue.version} · ${dat.catalogue.games.size} records\n${dat.catalogue.source}", color = palette.textMuted)
                }
                TextButton(onClick = { model.removeDat(dat.file) }, enabled = !state.busy) { Text("Remove") }
            }
        }
        if (state.busy) {
            if (state.progressTotal > 0) {
                LinearProgressIndicator(progress = { state.progressDone / state.progressTotal.toFloat() }, modifier = Modifier.fillMaxWidth())
                Text("${state.progressDone} of ${state.progressTotal} files", color = palette.textMuted)
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = model::stop) { Text("Stop") }
        } else {
            InkButton(onClick = model::scan, enabled = state.folder != null && state.dats.isNotEmpty()) { Text("Scan library") }
            TextButton(onClick = model::fullScan, enabled = state.folder != null && state.dats.isNotEmpty()) { Text("Full rescan (ignore cache)") }
        }
        if (state.status.isNotBlank()) Text(state.status, color = palette.text)
        if (state.matches.isNotEmpty()) {
            Text("Review changes", style = MaterialTheme.typography.titleLarge, color = palette.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = model::selectAll, enabled = !state.busy) { Text("Select all") }
                TextButton(onClick = model::clearSelection, enabled = !state.busy) { Text("Clear selection") }
            }
            InkButton(onClick = { confirm = true }, enabled = !state.busy && state.selected.isNotEmpty()) { Text("Apply ${state.selected.size} changes") }
        }
        }
        }
        items(state.matches, key = { it.game.path }) { match ->
            val change = state.renames[match.game.path]
            DataRow {
                Checkbox(checked = match.game.path in state.selected, onCheckedChange = { model.select(match.game.path, it) }, enabled = change != null && !state.busy)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(match.game.path, color = palette.text)
                    if (change != null) change.moves.forEach { (source, target) -> Text("$source → $target", color = palette.textMuted) }
                    else Text(if (match.matched != null) "Verified: ${match.matched?.name}. Already named, conflicting target, shared file, or unsupported system mapping." else match.reason, color = palette.textMuted)
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.library_organise_title)) },
        text = { Text(stringResource(R.string.library_organise_body, state.selected.size)) },
        confirmButton = { TextButton(onClick = { confirm = false; model.apply() }) { Text(stringResource(R.string.library_organise_confirm)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) } })
    if (sources) AlertDialog(onDismissRequest = { sources = false }, title = { Text(stringResource(R.string.library_sources_title)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.library_sources_body))
            OutlinedButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://datomatic.no-intro.org/index.php?page=download"))) }) { Text(stringResource(R.string.library_sources_open_nointro)) }
            OutlinedButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://redump.info/downloads"))) }) { Text(stringResource(R.string.library_sources_open_redump)) }
            OutlinedButton(onClick = model::loadSources, enabled = !state.busy) { Text(stringResource(R.string.library_sources_load_redump)) }
            state.sources.forEach { (name, url) -> TextButton(onClick = { model.download(url); sources = false }, enabled = !state.busy) { Text(name) } }
            if (state.status.isNotBlank()) Text(state.status)
        }
    }, confirmButton = { TextButton(onClick = { sources = false }) { Text(stringResource(R.string.library_sources_done)) } })
}

@Composable
internal fun LibraryToggle(label: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row {
        Checkbox(checked, onCheckedChange, enabled = enabled)
        Text(label, modifier = Modifier.weight(1f).padding(top = 12.dp), color = LocalMimirPalette.current.text)
    }
}
