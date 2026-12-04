@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.retros.console.emulation.settings.*
import org.retros.console.input.ControllerBindings
import org.retros.console.theme.*
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

/** The owner applies session effects and persists only the chosen scope. This panel owns neither. */
@Composable fun NativeHostSettingsPanel(
    settings: HostSettings, scope: CoreSettingsLayer, onChange: (HostSettings) -> Unit,
    onScopeChange: (CoreSettingsLayer) -> Unit, onReset: () -> Unit, enabled: Boolean = true,
    availableScopes: List<CoreSettingsLayer> = listOf(CoreSettingsLayer.SESSION, CoreSettingsLayer.GAME, CoreSettingsLayer.CORE),
    onControllerProfileSaved: ()->Unit={}, coreId: String?=null, onShaders: (()->Unit)?=null
) {
    require(availableScopes.isNotEmpty() && availableScopes.distinct().size == availableScopes.size &&
        availableScopes.all { it in setOf(CoreSettingsLayer.SESSION, CoreSettingsLayer.GAME, CoreSettingsLayer.CORE) } && scope in availableScopes)
    var keyCode by remember { mutableIntStateOf(KeyEvent.KEYCODE_BUTTON_A) }
    var choosingInput by remember { mutableStateOf(false) }
    var choosingTarget by remember { mutableStateOf(false) }
    var wizard by remember {mutableStateOf(false)}
    fun fraction(value: Float) = BigDecimal.valueOf(value.toDouble()).setScale(2, RoundingMode.HALF_UP).toFloat()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Game settings")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                availableScopes.forEach { layer ->
                    val label = when (layer) { CoreSettingsLayer.SESSION -> "Session"; CoreSettingsLayer.GAME -> "Game"; else -> "Core" }
                    ConsoleButton(label, { onScopeChange(layer) }, primary = layer == scope, enabled = enabled)
                }
            }
            Text(when (scope) { CoreSettingsLayer.SESSION -> "For this session only."; CoreSettingsLayer.GAME -> "Saved for this game. Session overrides can take priority."; else -> "Saved for this core. Game and session overrides can take priority." }, color = LocalTokens.current.muted)
            ConsoleButton("Reset this scope to inherited settings", onReset, enabled = enabled)
        }
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Controls")
            ConsoleButton("Guided controller setup",{wizard=true},enabled=enabled)
            Text("Built-in cores currently support one player. For multiplayer, choose a compatible external emulator on the game's page.", color = LocalTokens.current.muted)
            if (enabled) SettingSlider("Stick dead zone", settings.deadZone, .05f.. .95f, { onChange(settings.copy(deadZone = fraction(it).coerceIn(.05f, .95f))) }, "${(settings.deadZone * 100).roundToInt()}%", .05f)
            else Text("Stick dead zone: ${(settings.deadZone * 100).roundToInt()}%")
            ConsoleButton("Input · ${hostInputLabel(keyCode)}", { choosingInput = true }, enabled = enabled)
            ConsoleButton("Maps to · ${settings.inputMapping[keyCode]?.let { HostSettings.buttonLabels[it] } ?: "Not mapped"}", { choosingTarget = true }, enabled = enabled)
            ConsoleButton("Restore default input mapping", { onChange(settings.copy(inputMapping = HostSettings.defaultInputMapping)) }, enabled = enabled && settings.inputMapping != HostSettings.defaultInputMapping)
            Text("Remaps affect gameplay keys and the left stick's D-pad directions. Frontend confirmation, Back and the session menu remain available.", color = LocalTokens.current.muted)
        }
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Picture")
            onShaders?.let { ConsoleButton("Video shaders",it,enabled=enabled) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HostAspect.entries.forEach { aspect -> ConsoleButton(aspect.label, { onChange(settings.copy(aspect = aspect)) }, primary = aspect == settings.aspect, enabled = enabled) }
            }
            if (enabled) SettingToggle("Integer scaling", "Whole native pixels when they fit; otherwise fit the selected aspect ratio. Stretch fills the screen.", settings.integerScaling) { onChange(settings.copy(integerScaling = it)) }
            else Text("Integer scaling: ${if (settings.integerScaling) "On" else "Off"}")
        }
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Audio")
            if (enabled) {
                SettingSlider("Game audio volume", settings.audioVolume, 0f..1f, { onChange(settings.copy(audioVolume = fraction(it).coerceIn(0f, 1f))) }, "${(settings.audioVolume * 100).roundToInt()}%", .05f)
            } else Text("Game audio volume: ${(settings.audioVolume * 100).roundToInt()}%")
            if(coreId=="dolphin") Text("Audio latency is managed automatically by Dolphin's Android audio backend.",color=LocalTokens.current.muted)
            else {
                if(enabled) SettingSlider("Audio latency", settings.audioLatencyMs.toFloat(), 16f..250f, { onChange(settings.copy(audioLatencyMs = it.roundToInt().coerceIn(16, 250))) }, "${settings.audioLatencyMs} ms", 1f)
                else Text("Audio latency: ${settings.audioLatencyMs} ms")
                Text("Lower latency can crackle on a busy device. Android's minimum audio buffer still applies.", color = LocalTokens.current.muted)
            }
        }
        if(enabled)NativeMetricsSettings(settings,onChange)
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Save progress")
            if (enabled) SettingToggle("Periodic autosave", "Save battery-backed progress periodically. Manual save states remain separate.", settings.autosave) { onChange(settings.copy(autosave = it)) }
            else Text("Periodic autosave: ${if (settings.autosave) "On" else "Off"}")
        }
    }
    if(wizard)ControllerBindingWizard({wizard=false},onControllerProfileSaved)
    if (choosingInput && enabled) {
        val ordered = HostSettings.defaultInputMapping.keys.toList() + (HostSettings.allowedInputKeys - HostSettings.defaultInputMapping.keys).sorted()
        SelectionDialog("Choose gameplay input", ordered.map { it.toString() to hostInputLabel(it) }, keyCode.toString(),
            { keyCode = it.toInt(); choosingInput = false }, { choosingInput = false })
    }
    if (choosingTarget && enabled) SelectionDialog("Map ${hostInputLabel(keyCode)}", listOf("none" to "Not mapped") + HostSettings.buttonLabels.mapIndexed { index, label -> index.toString() to label },
        settings.inputMapping[keyCode]?.toString() ?: "none", { value -> onChange(settings.remap(keyCode, value.toIntOrNull())); choosingTarget = false }, { choosingTarget = false })
}

private fun hostInputLabel(code: Int): String = when (code) {
    in ControllerBindings.buttons -> "Controller ${ControllerBindings.label(code)}"
    KeyEvent.KEYCODE_DPAD_UP -> "D-pad Up"
    KeyEvent.KEYCODE_DPAD_DOWN -> "D-pad Down"
    KeyEvent.KEYCODE_DPAD_LEFT -> "D-pad Left"
    KeyEvent.KEYCODE_DPAD_RIGHT -> "D-pad Right"
    else -> "Keyboard ${KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')}"
}
