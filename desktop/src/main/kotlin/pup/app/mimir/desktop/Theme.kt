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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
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
    DesktopTool.Chd, DesktopTool.ChdExtract, DesktopTool.ChdUpgrade, DesktopTool.ChdMerge -> Color(0xFF2DD4E6); DesktopTool.Rvz, DesktopTool.RvzRestore -> Color(0xFFB197FC)
    DesktopTool.Zcci -> Color(0xFFB5E853); DesktopTool.Nsz, DesktopTool.Nsp, DesktopTool.Verify, DesktopTool.Extract, DesktopTool.Create -> Color(0xFFFF83AD)
    DesktopTool.Xiso -> Color(0xFF4ADE80); DesktopTool.Patch -> Ink
}
internal fun DesktopTool.icon(): ImageVector = when (this) {
    DesktopTool.Organizer -> Icons.Outlined.FolderCopy; DesktopTool.Archive -> Icons.Outlined.Inventory2
    DesktopTool.Chd -> Icons.Outlined.Album; DesktopTool.ChdExtract -> Icons.Outlined.Unarchive; DesktopTool.ChdUpgrade -> Icons.Outlined.Update; DesktopTool.ChdMerge -> Icons.Outlined.MergeType; DesktopTool.Rvz -> Icons.Outlined.Waves; DesktopTool.RvzRestore -> Icons.Outlined.Unarchive
    DesktopTool.Zcci -> Icons.Outlined.ViewInAr; DesktopTool.Nsz, DesktopTool.Nsp -> Icons.Outlined.SwapVert; DesktopTool.Verify -> Icons.Outlined.VerifiedUser
    DesktopTool.Extract -> Icons.Outlined.Unarchive; DesktopTool.Create -> Icons.Outlined.Inventory
    DesktopTool.Xiso -> Icons.Outlined.SportsEsports; DesktopTool.Patch -> Icons.Outlined.Build
}

/** Every colour the app uses is set here, so no Material default (the lavender ones) leaks into the screens. */
internal fun mimirColorScheme(dark: Boolean): ColorScheme = if (dark) darkColorScheme(
    primary = Ink, onPrimary = Navy, primaryContainer = Color(0xFF1E2D6B), onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFF9FB4FF), onSecondary = Navy, secondaryContainer = Color(0xFF22306E), onSecondaryContainer = Color(0xFFE8EEFF),
    tertiary = Color(0xFFFF83AD), onTertiary = Navy, tertiaryContainer = Color(0xFF4A1D33), onTertiaryContainer = Color(0xFFFFD9E6),
    background = Navy, onBackground = Color(0xFFE8EEFF), surface = Color(0xFF111934), onSurface = Color(0xFFE8EEFF),
    surfaceVariant = Color(0xFF18224A), onSurfaceVariant = Color(0xFFB3BFE1), outline = Color(0xFF6A78A8), outlineVariant = Color(0xFF2A3566),
    surfaceContainerLowest = Color(0xFF0B1024), surfaceContainerLow = Color(0xFF0F1630), surfaceContainer = Color(0xFF141C3E),
    surfaceContainerHigh = Color(0xFF1A2350), surfaceContainerHighest = Color(0xFF202B5E),
    error = Color(0xFFFF7A7A), onError = Navy, errorContainer = Color(0xFF4A1D24), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE8EEFF), inverseOnSurface = Navy, inversePrimary = Color(0xFF3550C8), scrim = Color(0xFF000000),
) else lightColorScheme(
    primary = Color(0xFF3550C8), onPrimary = Color.White, primaryContainer = Color(0xFFD9E2FF), onPrimaryContainer = Color(0xFF0C1A5C),
    secondary = Color(0xFF4A5CA8), onSecondary = Color.White, secondaryContainer = Color(0xFFCFDAFB), onSecondaryContainer = Color(0xFF0C1430),
    tertiary = Color(0xFFB0285D), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFD9E6), onTertiaryContainer = Color(0xFF3F0020),
    background = Color(0xFFE6ECF8), onBackground = Color(0xFF0C1430), surface = Color(0xFFF7F9FD), onSurface = Color(0xFF0C1430),
    surfaceVariant = Color(0xFFDDE5F5), onSurfaceVariant = Color(0xFF475478), outline = Color(0xFF6F7DA6), outlineVariant = Color(0xFFC3CDE6),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F5FC), surfaceContainer = Color(0xFFEBF0FA),
    surfaceContainerHigh = Color(0xFFE3E9F6), surfaceContainerHighest = Color(0xFFDBE3F3),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF1C2547), inverseOnSurface = Color(0xFFE8EEFF), inversePrimary = Ink, scrim = Color(0xFF000000),
)

/** A tool's colour, darkened on light backgrounds so it stays readable as text and as a button fill. */
internal fun DesktopTool.accentFor(dark: Boolean): Color = if (dark) accent() else lerp(accent(), Color.Black, 0.45f)

/** Colours the primary parts of one tool's screen (buttons, checkboxes, progress) with that tool's accent. */
@Composable
internal fun ToolTheme(tool: DesktopTool?, dark: Boolean, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val scheme = if (tool == null) base else {
        val accent = tool.accentFor(dark)
        base.copy(primary = accent, onPrimary = if (dark) Navy else Color.White,
            primaryContainer = accent.copy(alpha = 0.18f).compositeOver(base.surface), onPrimaryContainer = base.onSurface)
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, content = content)
}

/** Rubik on every text style (not just a few), with 13 sp as the smallest body size so paths and warnings stay readable. */
internal fun mimirTypography(): Typography {
    fun TextStyle.rubik(bold: Boolean = false) = copy(fontFamily = Rubik, fontWeight = if (bold) FontWeight.Bold else fontWeight)
    val t = Typography()
    return t.copy(
        displayLarge = t.displayLarge.rubik(true), displayMedium = t.displayMedium.rubik(true), displaySmall = t.displaySmall.rubik(true),
        headlineLarge = t.headlineLarge.rubik(true), headlineMedium = t.headlineMedium.rubik(true), headlineSmall = t.headlineSmall.rubik(true),
        titleLarge = t.titleLarge.rubik(), titleMedium = t.titleMedium.rubik(), titleSmall = t.titleSmall.rubik(),
        bodyLarge = t.bodyLarge.rubik(), bodyMedium = t.bodyMedium.rubik(),
        bodySmall = t.bodySmall.rubik().copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = t.labelLarge.rubik(), labelMedium = t.labelMedium.rubik().copy(fontSize = 13.sp), labelSmall = t.labelSmall.rubik().copy(fontSize = 12.sp),
    )
}

/** True when the colours currently in use are the dark ones (the theme can be forced, so this is not just the system setting). */
@Composable
internal fun isDarkTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f
