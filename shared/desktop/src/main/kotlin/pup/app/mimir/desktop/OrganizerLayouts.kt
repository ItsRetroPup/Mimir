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
import pup.app.mimir.domain.LayoutInfo
import pup.app.mimir.domain.info
import pup.app.mimir.domain.layoutOrder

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
