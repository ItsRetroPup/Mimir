package pup.app.mimir.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.nio.file.Path

enum class ShortcutKind(val title: String, val about: String) {
    Vita("Vita shortcuts", "Search the built-in PS Vita title list and save a .psvita or .dpt shortcut for a game installed in Vita3K, so your frontend can list and launch it."),
    Ps4("PS4 shortcuts", "Search the built-in PS4 catalogue (data from SerialStation) by title or CUSA ID and save a .dpt shortcut your frontend can launch. A game missing from the list can be entered by hand."),
}

/** One row in the results list: what the user sees, plus the ID that names the shortcut. */
private data class Candidate(val id: String, val title: String, val detail: String, val vita: VitaApp? = null, val ps4: Ps4Title? = null)

/** What a shortcut page remembers while you visit another page and come back. */
internal class ShortcutState(val kind: ShortcutKind) {
    var folder by mutableStateOf("")
    var query by mutableStateOf("")
    var format by mutableStateOf(VitaShortcutFormat.Psvita)
    var vitaTitles by mutableStateOf<List<VitaApp>>(emptyList())
    var ps4Titles by mutableStateOf<List<Ps4Title>>(emptyList())
    var loaded by mutableStateOf(false)
    var existing by mutableStateOf<Map<String, Path>>(emptyMap())
    var busy by mutableStateOf(false)
}

/**
 * Vita and PS4 shortcut page. Pick the folder your frontend reads shortcuts from, search, and press Add.
 * Each add or remove is confirmed first, and an existing file is never overwritten.
 */
@Composable
internal fun ShortcutScreen(state: ShortcutState, scope: CoroutineScope, defaultFolder: String, notify: (String) -> Unit) {
    val kind = state.kind
    var folder by state::folder
    var query by state::query
    var pending by remember { mutableStateOf<Pair<Candidate, Boolean>?>(null) } // candidate, removing?
    var manual by remember { mutableStateOf(false) }
    LaunchedEffect(defaultFolder) { if (folder.isBlank()) folder = defaultFolder }
    LaunchedEffect(kind) {
        if (!state.loaded) runCatching {
            withContext(Dispatchers.IO) { if (kind == ShortcutKind.Vita) state.vitaTitles = ShortcutData.vita() else state.ps4Titles = ShortcutData.ps4() }
        }.onSuccess { state.loaded = true }.onFailure { notify(it.message.orEmpty()) }
    }
    fun folderPath(): Path? = folder.takeIf { it.isNotBlank() }?.let { runCatching { Path.of(it) }.getOrNull() }
    /** Re-reads the folder, so the Add/Remove buttons always match what is really on disk. */
    fun refresh() {
        val path = folderPath() ?: run { state.existing = emptyMap(); return }
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { if (kind == ShortcutKind.Vita) ShortcutFiles.existingVita(path, state.format) else ShortcutFiles.existingPs4(path) } }
                .onSuccess { state.existing = it }
                .onFailure { state.existing = emptyMap(); notify(it.message.orEmpty()) }
        }
    }
    LaunchedEffect(folder, state.format, kind) { refresh() }
    fun run(candidate: Candidate, removing: Boolean) {
        val path = folderPath() ?: return notify("Choose a shortcut folder first.")
        state.busy = true
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (removing) { ShortcutFiles.remove(path, requireNotNull(state.existing[candidate.id]) { "That shortcut no longer exists." }); "Removed ${candidate.title}" }
                    else {
                        if (candidate.vita != null) ShortcutFiles.addVita(path, candidate.vita, state.format) else ShortcutFiles.addPs4(path, requireNotNull(candidate.ps4))
                        "Added ${candidate.title}"
                    }
                }
            }.onSuccess { notify(it) }.onFailure { notify(it.message ?: "The shortcut could not be changed.") }
            state.busy = false; refresh()
        }
    }
    val results = remember(query, state.vitaTitles, state.ps4Titles, kind) {
        if (kind == ShortcutKind.Vita) VitaCatalog.search(state.vitaTitles, query).map { Candidate(it.titleId, it.title, it.titleId, vita = it) }
        else Ps4Shortcuts.search(state.ps4Titles, query).map { Candidate(it.id, it.title, listOf(it.id, it.region).filter(String::isNotBlank).joinToString(" · "), ps4 = it) }
    }
    val total = if (kind == ShortcutKind.Vita) state.vitaTitles.size else state.ps4Titles.size
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(kind.title, style = MaterialTheme.typography.headlineMedium)
        Text(kind.about, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathField("Shortcut folder", folder, !state.busy, { folder = it }, onEnter = ::refresh) { choosePath(true)?.let { folder = it } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (kind == ShortcutKind.Vita) Choice("Format", state.format, VitaShortcutFormat.entries, { it.displayName }, !state.busy) { state.format = it }
            if (kind == ShortcutKind.Ps4) OutlinedButton(onClick = { manual = true }, enabled = !state.busy) { Text("Enter title and CUSA ID") }
            Text(if (state.loaded) "$total titles · ${state.existing.size} shortcut(s) in this folder" else "Loading the title list…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(query, { query = it }, label = { Text(if (kind == ShortcutKind.Vita) "Search title or app ID" else "Search title or CUSA ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        when {
            query.isBlank() -> Text(if (kind == ShortcutKind.Vita) "Type a game's name to find it." else "Search the catalogue, or enter a missing game by hand.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            results.isEmpty() -> Text(if (kind == ShortcutKind.Vita) "No matching titles." else "No matching titles. You can enter the game by hand.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(results, key = { it.id + it.title }) { candidate ->
                val exists = candidate.id in state.existing
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(candidate.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(candidate.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(enabled = !state.busy && folderPath() != null, onClick = { pending = candidate to exists }) { Text(if (exists) "Remove" else "Add") }
                }
                HorizontalDivider()
            }
        }
        if (results.size >= 100) Text("Showing the first 100 matches. Refine your search.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    pending?.let { (candidate, removing) ->
        val file = candidate.vita?.let { VitaAppIdPlanner.buildPlan(listOf(it), emptyList(), state.format).changes.firstOrNull()?.targetFiles?.firstOrNull() } ?: candidate.ps4?.fileName
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(if (removing) "Remove shortcut?" else "Create shortcut?") },
            text = { Text("${candidate.title}\n${candidate.id}\n${if (removing) state.existing[candidate.id]?.fileName ?: "" else file.orEmpty()}") },
            confirmButton = { TextButton(onClick = { run(candidate, removing); pending = null }) { Text(if (removing) "Remove" else "Create") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
    if (manual) {
        var title by remember { mutableStateOf("") }
        var id by remember { mutableStateOf("") }
        val validId = Regex("CUSA[0-9]{5}").matches(id)
        AlertDialog(onDismissRequest = { manual = false }, title = { Text("PS4 shortcut") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Game title") }, singleLine = true)
                OutlinedTextField(id, { id = it.uppercase().trim() }, label = { Text("CUSA ID") }, singleLine = true, isError = id.isNotEmpty() && !validId, supportingText = { Text("Example: CUSA03173") })
            }
        }, confirmButton = { TextButton(enabled = title.isNotBlank() && validId, onClick = {
            val entry = Ps4Title(id, "", title.trim()); pending = Candidate(entry.id, entry.title, entry.id, ps4 = entry) to (entry.id in state.existing); manual = false
        }) { Text("Review") } }, dismissButton = { TextButton(onClick = { manual = false }) { Text("Cancel") } })
    }
}
