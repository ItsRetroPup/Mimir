package pup.app.mimir.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import pup.app.mimir.R
import pup.app.mimir.domain.DuplicateDetector

@Composable
internal fun DuplicateScreen(contentFocus: FocusRequester, modifier: Modifier = Modifier, model: LibraryViewModel = viewModel(key = "duplicates")) {
    val state by model.state.collectAsState()
    var keepers by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reviewFolder by remember { mutableStateOf<Uri?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val groups = remember(state.scan) { DuplicateDetector.groups(state.scan?.games.orEmpty()) }
    LaunchedEffect(state.scan) { keepers = emptyMap(); selected = emptySet() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::setFolder) }
    val reviewPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { model.runJob { model.repository.persistFolder(uri) }; reviewFolder = uri }
    }
    val palette = LocalMimirPalette.current
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SetupPanel {
            Text(state.folder?.let { Uri.decode(it.lastPathSegment) } ?: "Choose a ROM library folder", color = palette.text)
            InkButton(onClick = { picker.launch(state.folder) }, enabled = !state.busy, modifier = Modifier.focusRequester(contentFocus)) { Text("Choose ROM folder") }
            LibraryToggle("Deep scan CHD and RVZ", state.deep, !state.busy) { model.configure(deep = it) }
            Text("Exact content matches only. Different discs, regional releases and revisions with different content stay separate. Shared track files are protected.", color = palette.textMuted)
            InkButton(onClick = model::scan, enabled = !state.busy && state.folder != null) { Text("Find duplicates") }
            TextButton(onClick = model::fullScan, enabled = !state.busy && state.folder != null) { Text("Full rescan (ignore cache)") }
        }
        if (state.busy) {
            if (state.progressTotal > 0) {
                LinearProgressIndicator(progress = { state.progressDone / state.progressTotal.toFloat() }, modifier = Modifier.fillMaxWidth())
                Text("${state.progressDone} of ${state.progressTotal} files", color = palette.textMuted)
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = model::stop) { Text("Stop") }
        }
        if (state.status.isNotBlank()) Text(state.status, color = palette.text)
        if (state.scan != null && groups.isEmpty()) Text("No confirmed exact duplicates found. Unsupported or unreadable files are excluded.", color = palette.text)
        groups.forEach { group ->
            Text("Duplicate group · ${group.games.size} copies", style = MaterialTheme.typography.titleLarge, color = palette.text)
            group.games.forEach { game ->
                DataRow {
                    RadioButton(selected = keepers[group.key] == game.path, onClick = { keepers = keepers + (group.key to game.path); selected = selected - game.path }, enabled = !state.busy)
                    Column(Modifier.weight(1f)) { Text(game.path, color = palette.text); Text(if (keepers[group.key] == game.path) "Keep this copy" else "Choose keeper or select as extra", color = palette.textMuted) }
                    Checkbox(checked = game.path in selected, onCheckedChange = { selected = if (it) selected + game.path else selected - game.path },
                        enabled = !state.busy && keepers[group.key] != null && keepers[group.key] != game.path)
                }
            }
        }
        if (groups.isNotEmpty()) {
            Text("Choose a keeper in each group, then select only the extra copies to remove.", color = palette.textMuted)
            OutlinedButton(onClick = { reviewPicker.launch(reviewFolder) }, enabled = !state.busy) { Text("Choose review folder") }
            reviewFolder?.let { Text(Uri.decode(it.lastPathSegment), color = palette.textMuted) }
            InkButton(onClick = { confirm = "move" }, enabled = !state.busy && selected.isNotEmpty() && reviewFolder != null) { Text("Move ${selected.size} extras to review folder") }
            OutlinedButton(onClick = { confirm = "delete" }, enabled = !state.busy && selected.isNotEmpty()) { Text("Delete ${selected.size} selected extras") }
        }
        state.scan?.games?.filter { it.warning != null }?.forEach { Text("${it.path}: ${it.warning}", color = palette.textMuted) }
    }
    confirm?.let { action -> AlertDialog(onDismissRequest = { confirm = null }, title = { Text(stringResource(if (action == "delete") R.string.duplicates_delete_title else R.string.duplicates_move_title)) },
        text = { Column { Text(stringResource(R.string.duplicates_confirm_body, selected.size)); selected.sorted().forEach { Text(it) } } },
        confirmButton = { TextButton(onClick = {
            val chosen = selected.toSet(); val keep = keepers.toMap(); val folder = if (action == "move") reviewFolder else null
            confirm = null
            model.runJob {
                val root = requireNotNull(state.folder)
                val fresh = model.repository.scan(root, state.deep, true, model::checkActive, { path -> model.state.value = model.state.value.copy(status = "Verifying: $path") })
                val replacements = DuplicateDetector.replacements(DuplicateDetector.groups(fresh.games), keep, chosen)
                val count = model.repository.cleanDuplicates(root, fresh, replacements, folder, model::checkActive)
                model.state.value = model.state.value.copy(scan = null, matches = emptyList(), status = "Cleaned up $count duplicate copies. Keepers preserved.")
            }
        }) { Text(stringResource(if (action == "delete") R.string.duplicates_confirm_delete else R.string.duplicates_confirm_move)) } },
        dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } }) }
}
