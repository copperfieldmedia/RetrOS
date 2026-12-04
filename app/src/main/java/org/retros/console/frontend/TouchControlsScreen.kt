package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.input.TouchControls
import org.retros.console.theme.*

@Composable fun TouchControlsScreen(vm: AppViewModel) {
    val controllers by vm.connectedControllers.collectAsStateWithLifecycle()
    val providers by vm.providers.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context=LocalContext.current
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=20.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            Text(if(controllers.isEmpty())"No physical controller connected" else "Controller connected")
            if(controllers.isNotEmpty())Text(controllers.joinToString(" · "),color=LocalTokens.current.accentText)
            Text("Configure each emulator's supported touch controls below. These are available options; RetrOS cannot read whether they are enabled inside another app.",color=LocalTokens.current.muted)
        }}
        providers.filter {it.installed}.forEach {entry ->
            val guide=TouchControls.guide(entry.provider.id) ?: return@forEach
            item(key=entry.provider.id) {Panel(Modifier.fillMaxWidth()) {
                Text(entry.provider.name)
                Text(guide.mode.label,color=LocalTokens.current.accentText)
                if(entry.provider.id.startsWith("retroarch") && org.retros.console.emulator.RetroArchControllers.supportedVersion(entry.version) && settings.values["retroarch_controller_setup"]!="false" && settings.values["retroarch_touch_auto"]!="false")
                    Text("Automatic setup is on in Controllers. Quit RetroArch, then launch a game through RetrOS to apply it.",color=LocalTokens.current.accentText)
                Text(guide.steps)
                Text(guide.recovery,color=LocalTokens.current.muted)
                ConsoleButton("Open ${entry.provider.name}",{
                    runCatching {
                        val intent=context.packageManager.getLaunchIntentForPackage(entry.provider.packageName)
                            ?: error("Emulator unavailable")
                        // Use only the runtime's exported ordinary launcher.
                        context.startActivity(intent)
                    }.onFailure {vm.notify("Open ${entry.provider.name} from Android to configure its touch controls.")}
                })
            }}
        }
        if(providers.none {it.installed})item {Panel {Text("Install an emulator to see its touch-control options.")}}
    }
}
