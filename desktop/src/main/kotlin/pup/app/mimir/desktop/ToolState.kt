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

/**
 * Everything one tool screen remembers: chosen folders, options, scan results and selection.
 * It lives outside the screen, so switching to another tool and back keeps your place.
 */
internal class ToolState {
    var input by mutableStateOf("")
    var output by mutableStateOf("")
    var patch by mutableStateOf("")
    var format by mutableStateOf(RomArchiveFormat.Zip)
    var preset by mutableStateOf(FrontendPreset.Other)
    var replacePlaylists by mutableStateOf(false)
    var system by mutableStateOf(ChdSystem.PlayStation1)
    var disc by mutableStateOf(ChdDiscType.Dvd)
    var nsz by mutableStateOf(NszOptions())
    var delete by mutableStateOf(false)
    var overwrite by mutableStateOf(false)
    /** Full paths of the games chosen in the Library; the next scan is limited to them. Null scans the whole folder. */
    var only by mutableStateOf<Set<String>?>(null)
    /** Set by the Library so the screen scans as soon as it opens. */
    var autoScan by mutableStateOf(false)
    var estimate by mutableStateOf<String?>(null)
    var estimating by mutableStateOf(false)
    var estimateToken by mutableStateOf<StopToken?>(null)
    var preview by mutableStateOf<Preview?>(null)
    var selected by mutableStateOf(setOf<String>())
    var scanning by mutableStateOf(false)
    var token by mutableStateOf<StopToken?>(null)
    var confirm by mutableStateOf(false)
    var query by mutableStateOf("")
    var descending by mutableStateOf(false)
}
