package pup.app.mimir.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import pup.app.mimir.domain.FrontendPreset

/** What each way of organising multi-disc games looks like, in words and as a small file tree. */
internal class LayoutInfo(val title: String, val worksWith: String, val effect: String, val tree: String)

private const val GAME = "Final Fantasy VII"
internal fun FrontendPreset.info(): LayoutInfo = when (this) {
    FrontendPreset.Other -> LayoutInfo("Playlist beside discs", "RetroArch, Batocera, Recalbox and most other frontends",
        "Nothing is moved. A playlist is added next to your discs.",
        "$GAME.m3u\n$GAME (Disc 1).chd\n$GAME (Disc 2).chd")
    FrontendPreset.DiscFolder -> LayoutInfo("Playlist and disc folder", "Batocera, Knulli, muOS, RetroArch",
        "Discs move into a folder named after the game. The playlist sits beside that folder.",
        "$GAME.m3u\n$GAME/\n  $GAME (Disc 1).chd\n  $GAME (Disc 2).chd")
    FrontendPreset.EsDe -> LayoutInfo("Folder as file", "ES-DE",
        "Discs and playlist move into one folder named like a playlist, so the frontend shows a single game.",
        "$GAME.m3u/\n  $GAME.m3u\n  $GAME (Disc 1).chd\n  $GAME (Disc 2).chd")
}

/** The layouts, in the order that goes from "least change" to "most tidy for one frontend". */
private val layoutOrder = listOf(FrontendPreset.Other, FrontendPreset.DiscFolder, FrontendPreset.EsDe)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutCards(selected: FrontendPreset, enabled: Boolean, choose: (FrontendPreset) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Layout", style = MaterialTheme.typography.titleMedium)
        Text("Choose how each multi-disc game ends up in your folder. The example shows a game with two discs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            layoutOrder.forEach { preset ->
                val info = preset.info(); val isSelected = preset == selected
                Surface(Modifier.width(270.dp).selectable(isSelected, enabled = enabled, role = Role.RadioButton) { choose(preset) },
                    shape = RoundedCornerShape(12.dp), color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(info.title, style = MaterialTheme.typography.titleMedium)
                        Text(info.worksWith, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(info.effect, style = MaterialTheme.typography.bodySmall)
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            Text(info.tree, Modifier.fillMaxWidth().padding(8.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 5)
                        }
                    }
                }
            }
        }
    }
}
