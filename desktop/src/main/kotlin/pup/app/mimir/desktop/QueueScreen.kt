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
import androidx.compose.ui.semantics.*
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

/** The words and icon that tell a job's state, so colour is never the only signal. */
private fun JobStatus.label(): String = when (this) {
    JobStatus.Queued -> "Waiting"; JobStatus.Running -> "Running"; JobStatus.Completed -> "Completed"
    JobStatus.Failed -> "Failed"; JobStatus.Cancelled -> "Cancelled"; JobStatus.Interrupted -> "Interrupted"
}
private fun JobStatus.icon(): ImageVector = when (this) {
    JobStatus.Queued -> Icons.Outlined.Schedule; JobStatus.Running -> Icons.Outlined.Autorenew; JobStatus.Completed -> Icons.Outlined.CheckCircle
    JobStatus.Failed -> Icons.Outlined.ErrorOutline; JobStatus.Cancelled -> Icons.Outlined.Cancel; JobStatus.Interrupted -> Icons.Outlined.WarningAmber
}

@Composable
internal fun QueueScreen(jobs: List<JobRecord>, queue: WorkQueue, scope: CoroutineScope, notify: (String) -> Unit) {
    var reset by remember { mutableStateOf(false) }
    var resetStats by remember { mutableStateOf(false) }
    var stopNow by remember { mutableStateOf(false) }
    val stats by queue.stats.collectAsState()
    val dark = isDarkTheme()
    val running = jobs.any { it.status == JobStatus.Running }
    val waiting = jobs.any { it.status == JobStatus.Queued }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Queue & history", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Box {
                var menu by remember { mutableStateOf(false) }
                TextButton(enabled = jobs.any { it.status in setOf(JobStatus.Completed, JobStatus.Failed, JobStatus.Cancelled, JobStatus.Interrupted) }, onClick = { menu = true }) { Text("Export report") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    listOf("HTML page" to "html", "CSV spreadsheet" to "csv", "JSON data" to "json").forEach { (label, extension) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; exportReport(jobs, extension, notify) })
                    }
                }
            }
            TextButton(onClick = { resetStats = true }) { Text("Reset stats") }
            TextButton(onClick = { reset = true }) { Text("Clear history") }
        }
        // The reward for all this work: how much space it has freed.
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (stats.totalGames > 0) {
                    Text("Saved ${size(maxOf(0L, stats.totalSpaceSavedBytes))}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("across ${stats.totalGames} ${if (stats.totalGames == 1) "game" else "games"}", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(DesktopTool.entries.filter { stats.usage(it.name).games > 0 }.joinToString("   ·   ") { tool ->
                        val usage = stats.usage(tool.name)
                        "${tool.title}: ${usage.games} games, ${size(maxOf(0L, usage.spaceSavedBytes))}"
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                } else {
                    Text("Nothing saved yet", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("Compress your first game and the space you save will add up here.", color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = waiting, onClick = { scope.launch { queue.resume() } }) { Text("Resume queue") }
            OutlinedButton(enabled = running, onClick = { queue.stopAfterCurrent() }) { Text("Stop after current") }
            OutlinedButton(enabled = running, onClick = { stopNow = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Stop now") }
            TextButton(enabled = waiting, onClick = { scope.launch { queue.cancelWaiting() } }) { Text("Cancel waiting") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (jobs.isEmpty()) item { Text("Your queue is empty. Choose a tool on the left, scan a folder and add jobs to see them here.", Modifier.padding(vertical = 40.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(jobs.reversed(), key = { it.item.id }) { job -> Surface(shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(job.item.tool.icon(), null, tint = job.item.tool.accentFor(dark)); Spacer(Modifier.width(12.dp))
                        Text(job.item.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val statusColor = if (job.status == JobStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(job.status.icon(), null, Modifier.size(18.dp), tint = statusColor)
                            Text(job.status.label(), color = statusColor, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    // A failure explains itself first, before the details.
                    if (job.message.isNotBlank()) SelectionContainerCompat(job.message)
                    Text("${job.item.tool.title} · ${job.phase}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (job.status == JobStatus.Running) job.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (job.status == JobStatus.Completed && job.item.tool == DesktopTool.Verify) Text("Verified: no problems found.", style = MaterialTheme.typography.bodyMedium)
                    if (job.status == JobStatus.Completed && job.item.tool == DesktopTool.Organizer) Text("Files moved and playlist written.", style = MaterialTheme.typography.bodyMedium)
                    if (job.status == JobStatus.Completed && job.item.tool == DesktopTool.Extract) {
                        Text("Extracted to ${job.item.target}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { runCatching { Desktop.getDesktop().open(Path.of(job.item.target).toFile()) }.onFailure { notify(it.message.orEmpty()) } }) { Text("Open extracted folder") }
                    }
                    if (job.status == JobStatus.Completed && job.item.tool !in setOf(DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Organizer)) {
                        val saves = job.item.tool !in setOf(DesktopTool.Patch, DesktopTool.Nsp, DesktopTool.Create)
                        val change = if (saves && job.item.inputBytes > 0 && job.outputBytes > 0) (job.outputBytes - job.item.inputBytes) * 100 / job.item.inputBytes else null
                        Text("${size(job.item.inputBytes)} → ${size(job.outputBytes)}${change?.let { if (it <= 0) " (−${-it}%)" else " (+$it%)" }.orEmpty()}",
                            style = MaterialTheme.typography.titleSmall, color = if (change != null && change < 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        TextButton(onClick = { runCatching { Desktop.getDesktop().open(Path.of(job.item.target).parent.toFile()) }.onFailure { notify(it.message.orEmpty()) } }) { Text("Open output folder") }
                    }
                    if (job.status == JobStatus.Interrupted) Text("Review your files and scan again before retrying.", style = MaterialTheme.typography.bodySmall)
                }
            } }
        }
    }
    if (stopNow) AlertDialog(onDismissRequest = { stopNow = false }, title = { Text("Stop the running job now?") },
        text = { Text("The job stops straight away and its unfinished work is removed. Your original files are kept. Waiting jobs stay in the queue.") },
        confirmButton = { TextButton(onClick = { queue.stopNow(); stopNow = false }) { Text("Stop now", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { stopNow = false }) { Text("Keep running") } })
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("Clear completed history?") }, text = { Text("Your files, active jobs and lifetime stats are kept.") },
        confirmButton = { TextButton(onClick = { scope.launch { queue.clearFinished() }; reset = false }) { Text("Clear history") } }, dismissButton = { TextButton(onClick = { reset = false }) { Text("Keep history") } })
    if (resetStats) AlertDialog(onDismissRequest = { resetStats = false }, title = { Text("Reset lifetime stats?") }, text = { Text("Your files and job history are kept. Saved totals will start again from zero.") },
        confirmButton = { TextButton(onClick = { queue.resetStats(); resetStats = false }) { Text("Reset stats") } }, dismissButton = { TextButton(onClick = { resetStats = false }) { Text("Keep stats") } })
}
@Composable private fun SelectionContainerCompat(text: String) { androidx.compose.foundation.text.selection.SelectionContainer { Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }

/** Saves the finished jobs as a report. The report is built from job history only; no ROM files are read. */
private fun exportReport(jobs: List<JobRecord>, extension: String, notify: (String) -> Unit) {
    val report = RunReport.from(jobs)
    val chosen = chooseSaveFile("Save run report", "mimir-report.$extension") ?: return
    val path = Path.of(if (chosen.endsWith(".$extension", true)) chosen else "$chosen.$extension")
    runCatching {
        val text = when (extension) { "csv" -> report.toCsv(); "json" -> report.toJson(); else -> report.toHtml() }
        Files.writeString(path, text)
    }.onSuccess { notify("Saved report to $path") }.onFailure { notify("Could not save the report: ${it.message}") }
}
