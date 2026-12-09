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

@Composable
internal fun SettingsScreen(storage: AppStorage, runtime: RuntimeBundle, prefs: Preferences, save: (Preferences) -> Unit, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope(); var license by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
      Column(Modifier.widthIn(max = 860.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Settings & licenses", style = MaterialTheme.typography.headlineMedium)
        SettingsCard("Appearance and updates") {
            Choice("Appearance", prefs.theme, listOf("system", "light", "dark"), { it.replaceFirstChar(Char::uppercase) }, true) { save(prefs.copy(theme = it)) }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(prefs.checkUpdates, { save(prefs.copy(checkUpdates = it)) }); Spacer(Modifier.width(12.dp)); Text("Check GitHub for updates at launch") }
            OutlinedButton(onClick = { scope.launch { runCatching { withContext(Dispatchers.IO) { Updates.check(System.getenv("MIMIR_RELEASE_REPOSITORY") ?: "ItsRetroPup/Mimir", "") } }.onSuccess { update -> if (update != null) openUrl(update.url) else notify("No newer release is available") }.onFailure { notify(it.message.orEmpty()) } } }) { Text("Check for updates") }
        }
        SettingsCard("Library and keys") {
            RomFolderField(prefs.romFolder) { save(prefs.copy(romFolder = it)) }
            Text("New tool screens start from this folder.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeysPanel(storage, notify)
            TextButton(onClick = { save(prefs.copy(onboarded = false)) }) { Text("Run the setup wizard again") }
        }
        SettingsCard("Performance") {
            Text("Limit how hard CHDMan works your computer, so you can keep using it while a job runs. Applies to the next job.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Choice("CHDMan CPU use", prefs.cpuThreads, CpuLimit.choices(), { CpuLimit.label(it) }, true) { save(prefs.copy(cpuThreads = it)) }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(prefs.lowPriority, { save(prefs.copy(lowPriority = it)) }); Spacer(Modifier.width(12.dp)); Text("Run CHDMan at low priority (macOS and Linux)") }
        }
        SettingsCard("Existing files") {
            Choice("If an output already exists", prefs.conflictPolicy, ConflictPolicy.entries, { it.label }, true) { save(prefs.copy(conflictPolicy = it)) }
            Text(prefs.conflictPolicy.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsCard("Converter tools") {
            DesktopTool.entries.filter { runtime.required(it).isNotEmpty() }.forEach { tool ->
                Text("${tool.title}: ${runtime.availability(tool) ?: "Installed · integrity checked before use"}", style = MaterialTheme.typography.bodyMedium)
            }
            Text("Keyboard: Ctrl or Cmd + 1 to 9 opens the tools in the sidebar order. Enter in a folder field starts the scan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("App data: ${storage.directory}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsCard("Open source") {
            Text("Mimir by RetroPup. Desktop code is MIT licensed. Bundled converters and libraries retain their own licenses.")
            SettingsScreenResource("index.txt").lineSequence().filter { it.endsWith(".txt") }.forEach { name ->
                TextButton(onClick = { license = SettingsScreenResource(name) }) { Text(name.substringBeforeLast('.')) }
            }
        }
      }
    }
    license?.let { text -> AlertDialog(onDismissRequest = { license = null }, title = { Text("License") }, text = { Box(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodySmall) } }, confirmButton = { TextButton(onClick = { license = null }) { Text("Close") } }) }
}
/** One titled group of settings on its own card, so the page reads as sections instead of one long list. */
@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge); content()
        }
    }
}
private fun SettingsScreenResource(name: String): String = object {}.javaClass.getResourceAsStream("/licenses/$name")?.bufferedReader()?.use { it.readText() } ?: "License text is unavailable. See THIRD_PARTY_NOTICES.md."
