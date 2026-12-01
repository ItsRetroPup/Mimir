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
internal fun QueueScreen(jobs: List<JobRecord>, queue: WorkQueue, scope: CoroutineScope, notify: (String) -> Unit) {
    var reset by remember { mutableStateOf(false) }
    var resetStats by remember { mutableStateOf(false) }
    val stats by queue.stats.collectAsState()
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Queue & history", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { resetStats = true }) { Text("Reset stats") }
            TextButton(onClick = { reset = true }) { Text("Clear history") }
        }
        Text("${stats.totalGames} conversions · ${size(stats.totalSpaceSavedBytes)} saved in total", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (stats.totalGames > 0) Text(DesktopTool.entries.filter { stats.usage(it.name).games > 0 }.joinToString("   ·   ") { tool ->
            val usage = stats.usage(tool.name)
            "${tool.title}: ${usage.games} games, ${size(maxOf(0L, usage.spaceSavedBytes))}"
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { scope.launch { queue.resume() } }) { Text("Resume queue") }
            OutlinedButton(onClick = { queue.stopAfterCurrent() }) { Text("Stop after current") }
            OutlinedButton(onClick = { queue.stopNow() }) { Text("Stop now") }
            TextButton(onClick = { scope.launch { queue.cancelWaiting() } }) { Text("Cancel waiting") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (jobs.isEmpty()) item { Text("Your queue is empty. Choose a tool to prepare your first job.", Modifier.padding(vertical = 40.dp)) }
            items(jobs.reversed(), key = { it.item.id }) { job -> Surface(shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(job.item.tool.icon(), null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp))
                        Text(job.item.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(job.status.name, color = if (job.status == JobStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${job.item.tool.title} · ${job.phase}", style = MaterialTheme.typography.bodySmall)
                    if (job.status == JobStatus.Running) job.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (job.message.isNotBlank()) SelectionContainerCompat(job.message)
                    if (job.status == JobStatus.Completed && job.item.tool == DesktopTool.Verify) Text("Verified: no problems found.", style = MaterialTheme.typography.bodySmall)
                    if (job.status == JobStatus.Completed && job.item.tool == DesktopTool.Extract) {
                        Text("Extracted to ${job.item.target}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { runCatching { Desktop.getDesktop().open(Path.of(job.item.target).toFile()) }.onFailure { notify(it.message.orEmpty()) } }) { Text("Open extracted folder") }
                    }
                    if (job.status == JobStatus.Completed && job.item.tool !in setOf(DesktopTool.Verify, DesktopTool.Extract)) {
                        Text("${size(job.item.inputBytes)} → ${size(job.outputBytes)}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { runCatching { Desktop.getDesktop().open(Path.of(job.item.target).parent.toFile()) }.onFailure { notify(it.message.orEmpty()) } }) { Text("Open output folder") }
                    }
                    if (job.status == JobStatus.Interrupted) Text("Review your files and scan again before retrying.", style = MaterialTheme.typography.bodySmall)
                }
            } }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("Clear completed history?") }, text = { Text("Your files, active jobs and lifetime stats are kept.") },
        confirmButton = { TextButton(onClick = { scope.launch { queue.clearFinished() }; reset = false }) { Text("Clear history") } }, dismissButton = { TextButton(onClick = { reset = false }) { Text("Keep history") } })
    if (resetStats) AlertDialog(onDismissRequest = { resetStats = false }, title = { Text("Reset lifetime stats?") }, text = { Text("Your files and job history are kept. Saved totals will start again from zero.") },
        confirmButton = { TextButton(onClick = { queue.resetStats(); resetStats = false }) { Text("Reset stats") } }, dismissButton = { TextButton(onClick = { resetStats = false }) { Text("Keep stats") } })
}
@Composable private fun SelectionContainerCompat(text: String) { androidx.compose.foundation.text.selection.SelectionContainer { Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
