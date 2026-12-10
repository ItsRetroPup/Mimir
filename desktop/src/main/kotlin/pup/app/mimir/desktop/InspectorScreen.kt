package pup.app.mimir.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.nio.file.Files
import java.nio.file.Path

internal class InspectorUiState {
    var file by mutableStateOf("")
    var info by mutableStateOf<RomInfo?>(null)
    var message by mutableStateOf("")
}

/** Shows what a ROM's header says about it. Only the first part of the file is read. */
@Composable
internal fun InspectorScreen(state: InspectorUiState, scope: CoroutineScope, notify: (String) -> Unit) {
    fun inspect() {
        val path = runCatching { SafeFiles.checked(Path.of(state.file)) }.getOrNull()
        if (path == null || !Files.isRegularFile(path)) { notify("Choose a ROM file."); return }
        state.info = null; state.message = ""
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val size = Files.size(path)
                    val header = Files.newInputStream(path).use { it.readNBytes(RomInspector.HEADER_BYTES) }
                    size to RomInspector.inspect(header, size)
                }
            }.onSuccess { (_, info) ->
                state.info = info
                if (info == null) state.message = "Mimir doesn't recognise this file as a Game Boy, Game Boy Advance, NES, SNES, Nintendo 64 or Mega Drive ROM. Compressed files (zip, 7z) and disc images aren't supported here."
            }.onFailure { state.message = "Could not read the file: ${it.message}" }
        }
    }
    Column(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("File inspector", style = MaterialTheme.typography.headlineMedium)
        Text("Pick a cartridge ROM and see what its header says: title, region, size and whether the header's own checksum agrees. Works for Game Boy, Game Boy Color, Game Boy Advance, NES, SNES, Nintendo 64 and Mega Drive. The file is only read, never changed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        PathField("ROM file", state.file, true, { state.file = it; state.info = null; state.message = "" }, onEnter = ::inspect) { choosePath(false)?.let { state.file = it; inspect() } }
        Button(enabled = state.file.isNotBlank(), onClick = ::inspect) { Text("Inspect") }
        if (state.message.isNotBlank()) Text(state.message)
        state.info?.let { info ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(info.system, style = MaterialTheme.typography.titleMedium)
                    info.fields.forEach { (name, value) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(name, Modifier.width(160.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value.ifBlank { "—" })
                        }
                    }
                    info.warnings.forEach { Text("⚠ $it", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}
