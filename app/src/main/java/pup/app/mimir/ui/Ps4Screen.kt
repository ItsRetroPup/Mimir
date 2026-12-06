package pup.app.mimir.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pup.app.mimir.domain.Ps4Catalog
import pup.app.mimir.domain.Ps4Title

internal data class Ps4State(
    val catalogue: List<Ps4Title> = emptyList(), val folder: Uri? = null,
    val folderName: String = "Choose a shortcut output folder", val existing: Map<String, Uri> = emptyMap(),
    val busy: Boolean = false, val message: String? = null,
)

internal class Ps4ViewModel(application: Application) : AndroidViewModel(application) {
    val state = MutableStateFlow(Ps4State())
    private val context get() = getApplication<Application>()
    private val prefs = application.getSharedPreferences("ps4-shortcuts", 0)
    init {
        runJob {
            val catalogue = context.assets.open("ps4_titles.csv").bufferedReader().use { Ps4Catalog.read(it.readText()) }
            state.update { it.copy(catalogue = catalogue) }
            prefs.getString("folder", null)?.let { stored ->
                val uri = Uri.parse(stored)
                if (context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }) loadFolder(uri)
            }
        }
    }
    fun selectFolder(uri: Uri) = runJob {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        loadFolder(uri)
        prefs.edit().putString("folder", uri.toString()).apply()
    }
    private fun loadFolder(uri: Uri) {
        val root = requireNotNull(DocumentFile.fromTreeUri(context, uri))
        val existing = root.listFiles().filter { it.name?.endsWith(".dpt", true) == true }.mapNotNull { file ->
            val contents = runCatching { context.contentResolver.openInputStream(file.uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            val id = contents?.let { Regex("^\\s*\\[ps4_game_id]\\s*(CUSA[0-9]{5})\\s*$").matchEntire(it)?.groupValues?.get(1) }
            id?.let { it to file.uri }
        }.toMap()
        state.update { it.copy(folder = uri, folderName = root.name ?: "Shortcut folder", existing = existing) }
    }
    fun add(title: Ps4Title) = runJob {
        val folder = requireNotNull(state.value.folder) { "Choose an output folder first." }
        loadFolder(folder)
        require(title.id !in state.value.existing) { "A shortcut for ${title.id} already exists." }
        val root = requireNotNull(DocumentFile.fromTreeUri(context, folder))
        require(root.findFile(title.fileName) == null) { "The target filename already exists." }
        val file = requireNotNull(root.createFile("application/octet-stream", title.fileName)) { "Unable to create shortcut." }
        try {
            requireNotNull(context.contentResolver.openOutputStream(file.uri, "wt")).use { it.write(title.contents.toByteArray()) }
        } catch (error: Exception) { file.delete(); throw error }
        loadFolder(folder)
        state.update { it.copy(message = "Added ${title.title}") }
    }
    fun remove(title: Ps4Title) = runJob {
        val uri = requireNotNull(state.value.existing[title.id]) { "Shortcut no longer exists." }
        require(DocumentFile.fromSingleUri(context, uri)?.delete() == true) { "Unable to remove shortcut." }
        state.value.folder?.let(::loadFolder)
        state.update { it.copy(message = "Removed ${title.title}") }
    }
    private fun runJob(block: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { block() } }
            catch (error: Exception) { state.update { it.copy(message = error.message ?: "Shortcut operation failed") } }
            finally { state.update { it.copy(busy = false) } }
        }
    }
}

@Composable
internal fun Ps4Screen(contentFocus: FocusRequester, modifier: Modifier = Modifier, model: Ps4ViewModel = viewModel()) {
    val state by model.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Ps4Title?>(null) }
    var removing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::selectFolder) }
    val results = remember(query, state.catalogue) {
        if (query.isBlank()) emptyList() else state.catalogue.filter {
            it.title.contains(query, true) || it.id.contains(query, true)
        }.take(100)
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SetupPanel {
            Text(state.folderName, color = LocalMimirPalette.current.text)
            InkButton(onClick = { picker.launch(state.folder) }, enabled = !state.busy, modifier = Modifier.focusRequester(contentFocus)) { Text("Choose output folder") }
            OutlinedButton(onClick = { manual = true }, enabled = !state.busy) { Text("Enter title and CUSA ID") }
        }
        Text("${state.catalogue.size} titles · Data: SerialStation", color = LocalMimirPalette.current.textMuted)
        OutlinedTextField(query, { query = it }, label = { Text("Search title or CUSA ID") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        state.message?.let { Text(it, color = LocalMimirPalette.current.text) }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (query.isBlank()) Text("Search the catalogue or enter a missing game manually.", color = LocalMimirPalette.current.textMuted)
        else if (results.isEmpty()) Text("No matching titles. You can enter the game manually.", color = LocalMimirPalette.current.textMuted)
        results.forEach { title ->
            DataRow {
                Column(Modifier.weight(1f)) {
                    Text(title.title, color = LocalMimirPalette.current.text)
                    Text("${title.id} · ${title.region}", color = LocalMimirPalette.current.textMuted)
                }
                val exists = title.id in state.existing
                OutlinedButton(onClick = { pending = title; removing = exists }, enabled = !state.busy && state.folder != null) {
                    Text(if (exists) "Remove" else "Add")
                }
            }
        }
        if (results.size == 100) Text("Showing the first 100 matches. Refine your search.", color = LocalMimirPalette.current.textMuted)
    }
    pending?.let { title ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(if (removing) "Remove shortcut?" else "Create shortcut?") },
            text = { Text("${title.title}\n${title.id}\n${title.fileName}") },
            confirmButton = { TextButton(onClick = { if (removing) model.remove(title) else model.add(title); pending = null }) { Text(if (removing) "Remove" else "Create") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
    if (manual) {
        var title by remember { mutableStateOf("") }
        var id by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { manual = false }, title = { Text("PS4 shortcut") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Game title") })
                OutlinedTextField(id, { id = it.uppercase().trim() }, label = { Text("CUSA ID") }, supportingText = { Text("Example: CUSA03173") })
            }
        }, confirmButton = { TextButton(enabled = title.isNotBlank() && Regex("CUSA[0-9]{5}").matches(id) && state.folder != null,
            onClick = { pending = Ps4Title(id, "", title.trim()); removing = false; manual = false }) { Text("Review") } },
            dismissButton = { TextButton(onClick = { manual = false }) { Text("Cancel") } })
    }
}
