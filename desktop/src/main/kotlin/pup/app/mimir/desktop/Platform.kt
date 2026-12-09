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

internal fun choosePath(directory: Boolean, extensions: Array<String>? = null): String? {
    if (!directory || System.getProperty("os.name").lowercase().contains("mac")) {
        val property = "apple.awt.fileDialogForDirectories"
        val previous = System.getProperty(property)
        if (directory) System.setProperty(property, "true")
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, if (directory) "Choose ROM folder" else "Choose file", java.awt.FileDialog.LOAD)
        return try {
            if (extensions != null) dialog.setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", true) } }
            dialog.isVisible = true
            dialog.file?.let { File(dialog.directory, it).absolutePath }
        } finally {
            dialog.dispose()
            if (directory) { if (previous == null) System.clearProperty(property) else System.setProperty(property, previous) }
        }
    }
    // AWT has no directory-only dialog on Windows/Linux; use the system Swing look and feel.
    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    val chooser = JFileChooser().apply {
        fileSelectionMode = if (directory) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY
        if (extensions != null) fileFilter = FileNameExtensionFilter(extensions.joinToString(", "), *extensions)
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
}
/** Asks where to save a file. Returns the chosen path, or null if the person cancelled. */
internal fun chooseSaveFile(title: String, suggestedName: String): String? {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.SAVE).apply { file = suggestedName }
    return try {
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it).absolutePath }
    } finally { dialog.dispose() }
}
internal fun openUrl(url: String) { runCatching { Desktop.getDesktop().browse(java.net.URI(url)) } }
internal fun size(bytes: Long): String {
    val units = listOf("B", "KiB", "MiB", "GiB", "TiB"); var n = bytes.toDouble(); var unit = 0
    while (n >= 1024 && unit < units.lastIndex) { n /= 1024; unit++ }
    return if (unit == 0) "$bytes B" else "%.1f %s".format(n, units[unit])
}
