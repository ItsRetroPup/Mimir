package pup.app.mimir.desktop

import pup.app.mimir.domain.*

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

/** True when [text] names an existing folder. A blank value is fine (it just means "not chosen yet"). */
internal fun isUsableFolder(text: String): Boolean = text.isBlank() || runCatching { Files.isDirectory(Path.of(text)) }.getOrDefault(false)

/**
 * The prod.keys and titlekeys.txt import buttons with a "Imported / Not imported" status.
 * The wizard and Settings both use it, so the two places can never drift apart.
 */
@Composable
internal fun KeysPanel(storage: AppStorage, notify: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    // Bumping this number makes the status lines below re-check the disk after an import.
    var refresh by remember { mutableStateOf(0) }
    val hasKeys = remember(refresh) { Files.isRegularFile(storage.keys) }
    val hasTitleKeys = remember(refresh) { Files.isRegularFile(storage.titleKeys) }
    fun import(what: String, action: (Path) -> Unit) {
        choosePath(false)?.let { path -> scope.launch {
            runCatching { withContext(Dispatchers.IO) { action(Path.of(path)) } }
                .onSuccess { refresh++; notify("$what imported into private storage") }
                .onFailure { notify(it.message.orEmpty()) }
        } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        KeyRow("prod.keys", "Needed for Switch tools (NSZ, NSP, Verify, Extract).", hasKeys, Icons.Outlined.Key) { import("Keys") { storage.importKeys(it) } }
        KeyRow("titlekeys.txt", "Optional. Only needed for titles whose keys are not in your NSP.", hasTitleKeys, Icons.Outlined.VpnKey) { import("Title keys") { storage.importTitleKeys(it) } }
        Text("Keys are checked, then copied to Mimir's private folder on this computer. They are never uploaded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun KeyRow(name: String, hint: String, imported: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, pick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (imported) "Imported" else "Not imported", style = MaterialTheme.typography.labelLarge,
            color = if (imported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = pick) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (imported) "Replace" else "Choose file") }
    }
}

/** The folder where your ROMs live. Every tool starts from it; each tool screen can still use another folder. */
@Composable
internal fun RomFolderField(value: String, change: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PathField("ROM folder", value, true, change) { choosePath(true)?.let(change) }
        if (!isUsableFolder(value)) Text("That folder does not exist.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

/** Shown on first launch. Everything here can be changed later in Settings, so every step can be skipped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnboardingWizard(storage: AppStorage, prefs: Preferences, dark: Boolean, save: (Preferences) -> Unit, notify: (String) -> Unit) {
    var step by remember { mutableStateOf(0) }
    var rom by remember { mutableStateOf(prefs.romFolder) }
    val last = 3
    fun finish() = save(prefs.copy(onboarded = true, romFolder = rom.takeIf { isUsableFolder(it) }.orEmpty()))
    Column(Modifier.fillMaxSize().padding(40.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(if (dark) "images/mimir-light.png" else "images/mimir-dark.png"), "Mimir logo", Modifier.size(48.dp))
                Text("Welcome to Mimir", style = MaterialTheme.typography.headlineMedium)
            }
            LinearProgressIndicator(progress = { (step + 1f) / (last + 1) }, modifier = Modifier.fillMaxWidth())
            Text("Step ${step + 1} of ${last + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            when (step) {
                0 -> {
                    Text("Let's set up your library", style = MaterialTheme.typography.titleLarge)
                    Text("Mimir organises, compresses and checks your game library. Three quick things to set up, and you can skip any of them. All of them can be changed later in Settings.")
                    Text("Here's what Mimir can do for you:", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DesktopTool.entries.filter { !it.inSwitchTools || it == DesktopTool.Nsz }.forEach { entry ->
                            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Row(Modifier.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(entry.icon(), null, Modifier.size(18.dp), tint = entry.accentFor(dark))
                                    Text(if (entry == DesktopTool.Nsz) "Switch Tools" else entry.title, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                1 -> {
                    Text("Switch keys", style = MaterialTheme.typography.titleLarge)
                    Text("Only needed if you work with Switch games. Skip this if you don't.")
                    KeysPanel(storage, notify)
                }
                2 -> {
                    Text("Your ROM folder", style = MaterialTheme.typography.titleLarge)
                    Text("Mimir will start every tool from this folder. You can still pick a different folder for any single job.")
                    RomFolderField(rom) { rom = it }
                }
                else -> {
                    Text("You're ready", style = MaterialTheme.typography.titleLarge)
                    Text("Pick a tool on the left, scan your library, and review every change before anything runs. Mimir never changes your files until you confirm.")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step < last) TextButton(onClick = { finish() }) { Text("Skip setup") }
                Spacer(Modifier.weight(1f))
                if (step > 0) OutlinedButton(onClick = { step-- }) { Text("Back") }
                if (step < last) Button(enabled = step != 2 || isUsableFolder(rom), onClick = { step++ }) { Text(if (step == 0) "Get started" else "Next") }
                else Button(onClick = { finish() }) { Text("Start using Mimir") }
            }
        }
    }
}
