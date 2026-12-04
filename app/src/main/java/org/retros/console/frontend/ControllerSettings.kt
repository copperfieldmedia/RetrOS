@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.retros.console.AppViewModel
import org.retros.console.input.*
import org.retros.console.theme.*

@Composable fun ControllerSettingsScreen(vm: AppViewModel,openTouchControls: ()->Unit={}) {
    val c by ControllerBindings.config.collectAsStateWithLifecycle()
    val connected by ReturnSession.connected.collectAsStateWithLifecycle()
    val input by vm.input.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val providers by vm.providers.collectAsStateWithLifecycle()
    val context=LocalContext.current
    var action by remember {mutableStateOf<Int?>(null)}
    var recording by remember {mutableStateOf(false)}
    var candidate by remember {mutableStateOf<Set<Int>>(emptySet())}
    var feedback by remember {mutableStateOf("")}
    var confirmCount by remember {mutableIntStateOf(0)}
    var bindingWizard by remember {mutableStateOf(false)}
    fun comboText(keys: Set<Int>)=keys.sorted().joinToString(" + ",transform=ControllerBindings::label)
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=20.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            Text("Built-in game controllers")
            ActionStrip {
                ConsoleButton("Guided controller setup",{bindingWizard=true},primary=true,compact=true)
                ConsoleButton("Touch controls",openTouchControls,compact=true)
            }
            ActionStrip {CaptureBindings(vm,settings.values)}
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Text("Frontend buttons")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) { listOf("Confirm" to c.confirm,"Back" to c.back,"Quick menu" to c.menu,"Previous tab" to c.previous,"Next tab" to c.next).forEachIndexed {index,(name,code)->
                ConsoleButton("$name · ${ControllerBindings.label(code)}",{action=index},compact=true)
            } }
            Text("These bindings control RetrOS menus. D-pad / left stick move focus. Enter confirms; Escape goes back. Assigning a used button swaps its previous action.",color=LocalTokens.current.muted)
            ConsoleButton("Reset frontend buttons",{ControllerBindings.save(c.copy(confirm=96,back=97,menu=108,previous=102,next=103))})
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Text("Return to RetrOS")
            val nativeExit=RetroArchInputPolicy.nativeExit(c.retroArchReturn)
            Text(when {
                !c.returnEnabled -> "Return shortcut is off"
                connected -> "Android controller access is connected"
                nativeExit -> "Built-in games and RetroArch use their own exit controls. Enable Android controller access for other emulators."
                else -> "Enable Android controller access below to use the return shortcut in external emulators."
            },color=LocalTokens.current.muted)
            SettingToggle("Enable return shortcut","For games launched by RetrOS.",c.returnEnabled) {ControllerBindings.save(c.copy(returnEnabled=it))}
            ChoiceRow("RetroArch return method",listOf("Automatic","Native exit","Service shortcut"),when(c.retroArchReturn){"native"->"Native exit";"service"->"Service shortcut";else->"Automatic"}) {
                ControllerBindings.save(c.copy(retroArchReturn=when(it){"Native exit"->"native";"Service shortcut"->"service";else->"auto"}))
            }
            if(nativeExit) {
                val ready=c.returnEnabled && settings.values["retroarch_controller_setup"]!="false" && providers.any {it.installed && it.provider.id.startsWith("retroarch") && org.retros.console.emulator.RetroArchControllers.supportedVersion(it.version) && !settings.values["retroarch_cores_${it.provider.packageName}"].isNullOrBlank()}
                if(!ready)Text("Native exit is not configured: enable the return shortcut and automatic setup, then link the cores folder for RetroArch 1.22.2. Until then, use RetroArch's Quit menu.",color=LocalTokens.current.accentText)
                Text("With native exit configured: hold Select / View for 2 seconds to quit back to RetrOS. Save first: this closes the game. Touchscreen Select also triggers it. A short Start + Select / Menu + View still opens Quick Menu.",color=LocalTokens.current.muted)
                Text("Uses RetroArch 1.22.2 automatic setup below. Quit and relaunch after changing methods. Custom combos and durations below apply to other emulators only.",color=LocalTokens.current.muted)
                Text("Automatic selects native exit on the tested OPPO CPH2025 / Android 13 to avoid controller input interference.",color=LocalTokens.current.muted)
            }
            Text(if(nativeExit)"Other emulators · service shortcut" else "Service shortcut")
            Text("${comboText(c.combo)} · hold ${c.holdMs/1000f}s")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton("Start + Select",{ControllerBindings.save(c.copy(combo=setOf(108,109)))})
                ConsoleButton("L3 + R3",{ControllerBindings.save(c.copy(combo=setOf(106,107)))})
                ConsoleButton("Custom combo",{candidate=emptySet();feedback="Hold two or three buttons together, then release.";recording=true})
            }
            ChoiceRow("Hold duration",listOf("0.6s","1.2s","2s"),when(c.holdMs){600L->"0.6s";2000L->"2s";else->"1.2s"}) {ControllerBindings.save(c.copy(holdMs=when(it){"0.6s"->600;"2s"->2000;else->1200}))}
            Text("The service shortcut returns without saving or closing the game. Its combo also reaches the game: choose buttons that will not cause unwanted actions. It needs Android controller access. Native exit above closes RetroArch instead.",color=LocalTokens.current.muted)
            Text("Android access is optional. RetrOS observes controller buttons and the foreground app name; it cannot read window contents. Android may show a broader accessibility warning.",color=LocalTokens.current.muted)
            ConsoleButton("Android controller access",{
                runCatching {context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}.onFailure {vm.notify("Open Android Settings → Accessibility → RetrOS controller return.")}
            })
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Text("RetroArch automatic setup")
            SettingToggle("Automatic controller setup","For RetroArch 1.22.2 games launched by RetrOS.",settings.values["retroarch_controller_setup"]!="false") {vm.option("retroarch_controller_setup",it.toString())}
            if(settings.values["retroarch_controller_setup"]!="false") {
                SettingToggle("Prefer physical Player 1","Prefer the first connected controller; retain its identity for reconnects.",settings.values["retroarch_player1_auto"]!="false") {vm.option("retroarch_player1_auto",it.toString())}
                SettingToggle("Xbox layout compatibility","Correct the older Xbox One profile only when Android reports its newer standard button layout. Requires automatic Player 1.",settings.values["retroarch_xbox_auto"]!="false") {vm.option("retroarch_xbox_auto",it.toString())}
                SettingToggle("Reconnect recovery","Keep a reconnected controller in its native slot. Disabled automatically when connected controllers share a name.",settings.values["retroarch_reconnect_auto"]!="false") {vm.option("retroarch_reconnect_auto",it.toString())}
                SettingToggle("Start + Select opens Quick Menu","Uses RetroArch's controller combo.",settings.values["retroarch_menu_auto"]!="false") {vm.option("retroarch_menu_auto",it.toString())}
                SettingToggle("Auto-hide touch controls","Use RetroArch's controller-connected overlay hiding.",settings.values["retroarch_touch_auto"]!="false") {vm.option("retroarch_touch_auto",it.toString())}
            }
            Text("Applies when RetroArch starts; quit it once after changing these options. Uses a private profile with your existing settings. Turning reconnect recovery off disables the native workaround; other switches fall back to your emulator settings. Disable automatic setup to use the original configuration.",color=LocalTokens.current.muted)
            Text("For controllers with identical names, connect them all before launch. If adding another mid-game, turn reconnect recovery off and quit/relaunch RetroArch. Identical models may also need manual player assignment.",color=LocalTokens.current.muted)
            Text("Custom overrides: keep an explicit folder in RetroArch → Settings → Directory → Configuration. If it is blank/default, choose your existing configuration folder or turn automatic setup off to retain its original fallback location.",color=LocalTokens.current.muted)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Text("Controller test");Text(input);Text("Confirm presses: $confirmCount")
            ActionStrip {
                ConsoleButton("Test confirm",{confirmCount++},compact=true)
                ConsoleButton("Detect controllers",{vm.notify(vm.device.read().first {it.name=="Controllers"}.value)},compact=true)
            }
            Text("RetroArch Quick Menu: Settings → Input → Hotkeys → Menu Toggle (Controller Combo) → Start + Select. Save Current Configuration. Xbox calls these Menu + View; PlayStation uses Options + Share. The return method above determines the exit shortcut. Frontend mappings do not remap gameplay.",color=LocalTokens.current.muted)
            Text("For other layouts, record a custom return combo. Analog-only triggers and system-reserved Home buttons cannot be captured as controller buttons. Reconnects may change RetroArch's Port 1 device; check Settings → Input → RetroPad Binds → Port 1 Controls if its menu combo stops responding.",color=LocalTokens.current.muted)
        }}
    }
    action?.let {index -> SelectionDialog("Choose button",ControllerBindings.buttons.map {it.toString() to ControllerBindings.label(it)},"",{ControllerBindings.bind(index,it.toInt());action=null},{action=null})}
    if(bindingWizard)ControllerBindingWizard({bindingWizard=false}) {vm.notify("Controller profile saved for built-in cores.")}
    if(recording) {
        DisposableEffect(Unit) {
            val held=mutableSetOf<Int>();var largest=setOf<Int>();var device: Int?=null
            ControllerBindings.capture={event ->
                if(device==null && event.action==KeyEvent.ACTION_DOWN)device=event.deviceId
                if(device==event.deviceId && event.repeatCount==0) {
                    if(event.action==KeyEvent.ACTION_DOWN)held.add(event.keyCode) else held.remove(event.keyCode)
                    if(held.size>largest.size)largest=held.toSet()
                    if(held.isEmpty() && largest.isNotEmpty()) {
                        if(largest.size in 2..3){candidate=largest;feedback="${comboText(largest)} — ready to save";ControllerBindings.capture=null}
                        else {feedback="Use two or three buttons together. Try again.";largest=emptySet();device=null}
                    }
                }
            }
            onDispose {ControllerBindings.capture=null}
        }
        LaunchedEffect(Unit) {delay(15000);if(candidate.isEmpty()){ControllerBindings.capture=null;feedback="Capture timed out. Close and try again."}}
        ConsoleDialog(onDismissRequest={recording=false},title={Text("Custom return combo")},text={Text(feedback)},confirmButton={ConsoleButton("Save combo",{ControllerBindings.save(c.copy(combo=candidate));recording=false},enabled=candidate.size in 2..3)},dismissButton={ConsoleButton("Cancel",{recording=false})})
    }
}
