package pup.app.mimir.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** Debug-only host fixes the real footer at a phone width on landscape-native hardware. */
class NarrowLayoutTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                MimirTheme(useDarkMode = true) {
                    var requested by remember { mutableStateOf(false) }
                    Box(Modifier.width(360.dp).fillMaxHeight()) {
                        Text(if (requested) "Conversion requested" else "Phone width: 360 dp", color = LocalMimirPalette.current.text)
                        LegendBar(
                            actions = listOf(
                                LegendAction("A", "Select"),
                                LegendAction("B", "Back", onClick = {}),
                                LegendAction("X", "Scan", onClick = {}),
                                LegendAction("Y", "Convert 123 games", emphasised = true, onClick = { requested = true }),
                            ),
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}
