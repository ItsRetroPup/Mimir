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

internal val Ink = Color(0xFF7FA7FF)
internal val Navy = Color(0xFF0B1024)
internal val Rubik = FontFamily(Font("fonts/rubik.ttf"))
internal fun DesktopTool.accent() = when (this) {
    DesktopTool.Organizer -> Color(0xFFFF8A3D); DesktopTool.Archive -> Color(0xFFFFC93C)
    DesktopTool.Chd -> Color(0xFF2DD4E6); DesktopTool.Rvz -> Color(0xFFB197FC)
    DesktopTool.Zcci -> Color(0xFFB5E853); DesktopTool.Nsz, DesktopTool.Nsp, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create -> Color(0xFFFF83AD)
    DesktopTool.Xiso -> Color(0xFF4ADE80); DesktopTool.Patch -> Ink
}
internal fun DesktopTool.icon(): ImageVector = when (this) {
    DesktopTool.Organizer -> Icons.Outlined.FolderCopy; DesktopTool.Archive -> Icons.Outlined.Inventory2
    DesktopTool.Chd -> Icons.Outlined.Album; DesktopTool.Rvz -> Icons.Outlined.Waves
    DesktopTool.Zcci -> Icons.Outlined.ViewInAr; DesktopTool.Nsz, DesktopTool.Nsp -> Icons.Outlined.SwapVert; DesktopTool.Verify -> Icons.Outlined.VerifiedUser
    DesktopTool.Extract -> Icons.Outlined.Unarchive; DesktopTool.Create -> Icons.Outlined.Inventory
    DesktopTool.Xiso -> Icons.Outlined.SportsEsports; DesktopTool.Patch -> Icons.Outlined.Build
}
