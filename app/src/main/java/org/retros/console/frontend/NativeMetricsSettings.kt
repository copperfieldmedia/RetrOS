@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.retros.console.emulation.settings.HostSettings
import org.retros.console.theme.*

@Composable fun NativeMetricsSettings(settings: HostSettings,change: (HostSettings)->Unit) {
    Panel(Modifier.fillMaxWidth()) {
        SettingToggle("Performance overlay","Live metrics in the game. Saved using the scope selected above.",settings.metricsEnabled){change(settings.copy(metricsEnabled=it))}
        if(settings.metricsEnabled) {
            Text("Dolphin reports emulated video fields (VI/s); other cores report emulated frames. These are separate from the display's refresh rate.",color=LocalTokens.current.muted)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(1 to "FPS",2 to "Speed",4 to "Frame interval",8 to "Resolution",16 to "Audio",32 to "Memory",64 to "Session time",128 to "Thermals").forEach {(bit,label)->
                    ConsoleButton(label,{change(settings.copy(metricsMask=settings.metricsMask xor bit))},primary=settings.metricsMask and bit!=0)
                }
            }
            ChoiceRow("Position",listOf("Top left","Top right","Bottom left","Bottom right"),settings.metricsPosition.replace('-',' ').replaceFirstChar(Char::uppercase)){
                change(settings.copy(metricsPosition=it.lowercase().replace(' ','-')))
            }
        }
    }
}
