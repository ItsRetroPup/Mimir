package pup.app.mimir.desktop

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pup.app.mimir.domain.*
import java.nio.file.Path

/**
 * Preview of a batch of renames, shared by every feature that renames files. Nothing happens until you confirm,
 * a rename never overwrites a file, and the last rename can be undone from here. [onApplied] runs after a rename or undo
 * so the caller can drop results that are now out of date.
 */
@Composable
internal fun ColumnScope.RenamePreview(plan: RenamePlan, root: String, journal: Path, scope: CoroutineScope, notify: (String) -> Unit, intro: String, onApplied: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var undoCount by remember { mutableStateOf(FileRenamer.journalSize(journal)) }
    Text(intro, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${plan.renames.size} to rename · ${plan.alreadyCorrect} already correct · ${plan.skipped.size} skipped", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Button(enabled = plan.renames.isNotEmpty() && !busy, onClick = { confirm = true }) { Text("Rename ${plan.renames.size} files…") }
        OutlinedButton(enabled = undoCount > 0 && !busy, onClick = {
            busy = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { FileRenamer.undo(journal) } }
                    .onSuccess { notify(if (it.failed.isEmpty()) "Undone: ${it.restored} files have their old names back." else "Restored ${it.restored} files. ${it.failed.size} could not be restored, for example: ${it.failed.first()}") ; onApplied() }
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
        text = { Text("This renames files in ${root}. No file is overwritten or deleted, and you can undo it from this page until the next rename.") },
        confirmButton = {
            Button(onClick = {
                confirm = false; busy = true
                val root = Path.of(root)
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { FileRenamer.apply(root, plan, journal, java.time.Instant.now().toString(), StopToken()) } }
                        .onSuccess { notify("Renamed ${it.renamed} files." + if (it.failed.isEmpty()) "" else " ${it.failed.size} failed, for example: ${it.failed.first()}"); onApplied() }
                        .onFailure { notify("Rename stopped: ${it.message}") }
                    undoCount = FileRenamer.journalSize(journal); busy = false
                }
            }) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}
