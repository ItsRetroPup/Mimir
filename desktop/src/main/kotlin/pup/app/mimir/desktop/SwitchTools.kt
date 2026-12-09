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

/** Tabs at the top of the Dolphin page. Each tab is one of the underlying jobs. */
@Composable
internal fun RvzToolsTabs(selected: DesktopTool, select: (DesktopTool) -> Unit) {
    val tabs = listOf(DesktopTool.Rvz to "Compress (ISO → RVZ)", DesktopTool.RvzRestore to "Restore (RVZ → ISO)")
    ScrollableTabRow(selectedTabIndex = tabs.indexOfFirst { it.first == selected }.coerceAtLeast(0), containerColor = Color.Transparent, edgePadding = 0.dp) {
        tabs.forEach { (tool, label) -> Tab(selected = tool == selected, onClick = { select(tool) }, text = { Text(label, maxLines = 1) }) }
    }
}

/** Tabs at the top of the CHDMan page. Each tab is one of the underlying jobs. */
@Composable
internal fun ChdToolsTabs(selected: DesktopTool, select: (DesktopTool) -> Unit) {
    val tabs = listOf(DesktopTool.Chd to "Compress (disc → CHD)", DesktopTool.ChdExtract to "Extract (CHD → disc)", DesktopTool.ChdUpgrade to "Upgrade old CHDs", DesktopTool.ChdMerge to "Merge CUE/BIN")
    ScrollableTabRow(selectedTabIndex = tabs.indexOfFirst { it.first == selected }.coerceAtLeast(0), containerColor = Color.Transparent, edgePadding = 0.dp) {
        tabs.forEach { (tool, label) -> Tab(selected = tool == selected, onClick = { select(tool) }, text = { Text(label, maxLines = 1) }) }
    }
}

/** Tabs at the top of the Switch Tools page. Each tab is one of the underlying jobs. */
@Composable
internal fun SwitchToolsTabs(selected: DesktopTool, select: (DesktopTool) -> Unit) {
    val tabs = listOf(DesktopTool.Nsz to "Compress (NSP/XCI → NSZ/XCZ)", DesktopTool.Nsp to "Decompress (NSZ/XCZ → NSP/XCI)", DesktopTool.Verify to "Verify", DesktopTool.Extract to "Extract", DesktopTool.Create to "Create NSP")
    ScrollableTabRow(selectedTabIndex = tabs.indexOfFirst { it.first == selected }.coerceAtLeast(0), containerColor = Color.Transparent, edgePadding = 0.dp) {
        tabs.forEach { (tool, label) -> Tab(selected = tool == selected, onClick = { select(tool) }, text = { Text(label, maxLines = 1) }) }
    }
}
