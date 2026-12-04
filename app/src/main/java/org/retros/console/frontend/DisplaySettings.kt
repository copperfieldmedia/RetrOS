@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.activity.compose.LocalActivity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.retros.console.AppViewModel
import org.retros.console.MainActivity
import org.retros.console.data.Settings
import org.retros.console.theme.*
import org.retros.console.display.*
import kotlinx.coroutines.delay

data class FrontendDisplays(val currentId: Int,val currentName: String,val width: Int,val height: Int,val flags: Int,val external: List<DisplayOutput>,val focused: Boolean)

internal fun displayOrientation(preference: String)=when(preference) {
    "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

@Composable fun rememberFrontendDisplays(): FrontendDisplays {
    val context=LocalContext.current
    val view=LocalView.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val manager=remember(context) {context.getSystemService(DisplayManager::class.java)}
    var revision by remember {mutableIntStateOf(0)}
    var focused by remember(view) {mutableStateOf(view.hasWindowFocus())}
    val configuration=LocalConfiguration.current
    DisposableEffect(manager,view,lifecycle) {
        val listener=object: DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int){revision++}
            override fun onDisplayRemoved(id: Int){revision++}
            override fun onDisplayChanged(id: Int){revision++}
        }
        var lastDisplay=view.display?.displayId
        val layout=View.OnLayoutChangeListener {_,_,_,_,_,_,_,_,_ ->
            val now=view.display?.displayId
            if(now!=lastDisplay){lastDisplay=now;revision++}
        }
        val focus=ViewTreeObserver.OnWindowFocusChangeListener {focused=it}
        val observer=LifecycleEventObserver {_,event -> if(event==Lifecycle.Event.ON_RESUME){revision++;focused=view.hasWindowFocus()}}
        manager.registerDisplayListener(listener,Handler(Looper.getMainLooper()))
        view.addOnLayoutChangeListener(layout)
        val tree=view.viewTreeObserver;tree.addOnWindowFocusChangeListener(focus)
        lifecycle.addObserver(observer)
        onDispose {manager.unregisterDisplayListener(listener);view.removeOnLayoutChangeListener(layout);if(tree.isAlive)tree.removeOnWindowFocusChangeListener(focus);lifecycle.removeObserver(observer)}
    }
    return remember(revision,configuration,focused,view.display?.displayId) {
        val current=view.display ?: manager.getDisplay(Display.DEFAULT_DISPLAY)
        val external=DisplayRouting.outputs(context)
        val metrics=context.resources.displayMetrics
        // Report the output mode, not app metrics that can subtract a phone cutout.
        val mode=current?.mode
        FrontendDisplays(current?.displayId ?: Display.DEFAULT_DISPLAY,current?.name ?: "Phone",mode?.physicalWidth ?: metrics.widthPixels,mode?.physicalHeight ?: metrics.heightPixels,current?.flags ?: 0,external,focused)
    }
}

@Composable fun ApplyDisplaySelection(vm: AppViewModel, settings: Settings, displays: FrontendDisplays, preference: String, target: Int, retry: Int) {
    val activity=LocalActivity.current as? MainActivity ?: return
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val orientation=displayOrientation(settings.values["display_orientation"].orEmpty())
    SideEffect { if(activity.requestedOrientation!=orientation) activity.requestedOrientation=orientation }
    val outputIds=displays.external.map { it.id }
    LaunchedEffect(preference,target,displays.currentId,outputIds,lifecycle,displays.focused,retry) {
        if (lifecycle!=Lifecycle.State.RESUMED || !displays.focused || activity.isFinishing || activity.isDestroyed) return@LaunchedEffect
        if (activity.returningHomeToGame() || activity.gameLaunchPending()) return@LaunchedEffect
        val television=activity is org.retros.console.HdmiConsoleActivity
        if (displays.currentId==target && television==(target>0)) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ConsoleDock.remember(activity,preference) }
        for (wait in listOf(0L,350L,1000L)) {
            if (wait>0) delay(wait)
            if (activity.isFinishing || activity.isDestroyed || !activity.hasWindowFocus()) return@LaunchedEffect
            val live=DisplayRouting.outputs(activity)
            if (target>0 && live.none { it.id==target }) return@LaunchedEffect
            try {
                ConsoleDock.open(activity,target)
                activity.finish()
                return@LaunchedEffect
            } catch (e: RuntimeException) {
                android.util.Log.w("RetrOSDisplay","Could not open console on display $target",e)
            }
        }
        vm.notify("Android could not open the selected display. Use Return to TV to retry or choose Phone.")
    }
}

@Composable internal fun InterfaceSizeControl(vm: AppViewModel,settings: Settings) {
    val scale=interfaceScale(settings.values)
    SettingSlider("UI size",scale,1f..2f,{
        val next=(kotlin.math.round(it*20)/20f).coerceIn(1f,2f)
        if(kotlin.math.abs(next-scale)>.001f)vm.option(INTERFACE_SCALE_OPTION,next.toString())
    },"${kotlin.math.round(scale*100).toInt()}%",increment=.05f)
    if(LocalInterfaceScale.current<scale-.001f)
        Text("Applied ${kotlin.math.round(LocalInterfaceScale.current*100).toInt()}% to keep this small window usable.",color=LocalTokens.current.muted,fontSize=12.sp)
}

@Composable fun DisplaySettingsScreen(vm: AppViewModel,settings: Settings,displays: FrontendDisplays) {
    val context=LocalContext.current
    val manager=remember(context) {ExternalDisplayManager.from(context)}
    val managed by (manager?.state ?: remember {kotlinx.coroutines.flow.MutableStateFlow(ExternalDisplayState())}).collectAsState()
    val outputs=if(manager!=null)managed.outputs else displays.external
    val selected=outputs.firstOrNull {it.id==displays.currentId} ?: outputs.firstOrNull()
    val output=settings.values["display_output"] ?: "auto"
    val orientation=settings.values["display_orientation"] ?: "auto"
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Interface size")
            InterfaceSizeControl(vm,settings)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(100,125,150,200).forEach {percent ->
                    val scale=percent/100f
                    ConsoleButton("$percent%",{vm.option(INTERFACE_SCALE_OPTION,scale.toString())},primary=kotlin.math.abs(interfaceScale(settings.values)-scale)<.001f,
                        modifier=Modifier.semanticsLabel("Interface size: $percent%").semantics {this.selected=kotlin.math.abs(interfaceScale(settings.values)-scale)<.001f})
                }
            }
            Text("Larger menus, buttons and text on every screen. Games and the HDMI signal keep their own resolution.",color=LocalTokens.current.muted,fontSize=13.sp)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Output")
            SettingToggle("Recover controller focus","Keep native games paused on the TV after reconnecting a controller. Works with RetrOS as Home; other launchers require optional Android controller access.",settings.values["controller_external_focus"]!="false") {vm.option("controller_external_focus",it.toString())}
            Text(if(displays.currentId==Display.DEFAULT_DISPLAY) "Phone" else displays.currentName,fontSize=20.sp)
            Text("${displays.width} × ${displays.height}",color=LocalTokens.current.muted,fontSize=13.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                (listOf("auto" to "Automatic","phone" to "Phone")+displays.external.distinctBy {it.key}.map {"external-key:${it.key}" to it.name}).forEach {(value,label) ->
                    ConsoleButton(label,{vm.option("display_output",value)},primary=output==value,modifier=Modifier.semanticsLabel("Output: $label").semantics {this.selected=output==value})
                }
            }
            Text(if(output.startsWith("external:") && displays.external.none {it.name==output.removePrefix("external:")}) "${output.removePrefix("external:")} is disconnected. Using the phone."
                else if(output.startsWith("external-key:") && displays.external.none {it.key==output.removePrefix("external-key:")}) "Saved display is disconnected. Using the phone."
                else if(displays.external.isEmpty()) "No external display available. RetrOS uses the phone until one connects."
                else "Automatic uses a connected external display. Phone keeps RetrOS on the handset.",color=LocalTokens.current.muted,fontSize=13.sp)
        }}
        if(selected!=null) item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Picture · ${selected.name}")
            val current=selected.modes.firstOrNull {it.id==selected.currentMode}
            val preference=manager?.requestedMode(selected) ?: settings.values["display_mode_${selected.key}"] ?: "auto"
            Text("Actual output: ${current?.label ?: "Unknown"}",fontSize=20.sp)
            Text("Requested: ${when(preference){"auto"->"Automatic 16:9";"system"->"Android default";else->selected.modes.firstOrNull {it.key==preference}?.label ?: "Unavailable mode"}}",color=LocalTokens.current.muted,fontSize=13.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                (listOf("auto" to "Automatic 16:9","system" to "Android default")+selected.modes.distinctBy {it.key}.sortedBy {it.width*it.height}.map {it.key to it.label}).forEach {(value,label) ->
                    ConsoleButton(label,{manager?.previewMode(selected,value)},primary=preference==value,enabled=manager!=null && displays.currentId==selected.id && !managed.savingMode,modifier=Modifier.semanticsLabel("Picture: $label").semantics {this.selected=preference==value})
                }
            }
            val result=displayModeResult(preference,selected,displays.currentId)
            if(managed.trial?.outputId==selected.id && managed.trial?.outputKey==selected.key) {
                val status=when(result) {
                    DisplayModeResult.APPLIED -> "Mode applied. Keep this picture?"
                    DisplayModeResult.SYSTEM_CHOICE -> "Android chooses the output mode. Save this preference?"
                    DisplayModeResult.NOT_APPLIED -> if(managed.remainingSeconds>12) "Waiting for Android to change the output…" else "Not applied — Android is still using ${current?.label ?: "the previous mode"}."
                    DisplayModeResult.UNKNOWN -> "Cannot verify the output mode."
                    DisplayModeResult.OTHER_OUTPUT -> "Open RetrOS on this display to test its picture."
                    DisplayModeResult.UNAVAILABLE -> "This mode is no longer available."
                }
                Text(if(managed.savingMode)"Saving display preference…" else status,color=if(result.canKeep)LocalTokens.current.accentText else LocalTokens.current.error,fontSize=16.sp)
                if(!managed.savingMode)Text("Previous preference returns in ${managed.remainingSeconds}s.",color=LocalTokens.current.muted,fontSize=12.sp)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    ConsoleButton(if(result==DisplayModeResult.SYSTEM_CHOICE)"Save preference" else "Keep picture",{
                        if(manager?.keepMode()!=true)vm.notify("The output change could not be confirmed. Previous preference retained.")
                    },primary=true,enabled=result.canKeep && !managed.savingMode)
                    ConsoleButton("Revert",{manager?.cancelMode()},enabled=!managed.savingMode)
                }
            } else if(managed.failedMode?.outputId==selected.id && managed.failedMode?.outputKey==selected.key) {
                val failed=managed.failedMode!!
                val label=selected.modes.firstOrNull {it.key==failed.mode}?.label ?: if(failed.mode=="auto")"Automatic 16:9" else failed.mode
                Text("Could not confirm $label. Previous preference restored.",color=LocalTokens.current.error,fontSize=16.sp)
            } else if(result==DisplayModeResult.NOT_APPLIED) {
                Text("Android has not applied the requested mode on this connection.",color=LocalTokens.current.error,fontSize=16.sp)
            }
            managed.modeSaveError?.let {Text(it,color=LocalTokens.current.error,fontSize=16.sp)}
            Text("Modes listed here are advertised capabilities. Some phones cannot switch the physical HDMI signal from an app, even when a mode is listed. Automatic prefers 60 Hz before resolution; requests apply while RetrOS is visible. Games retain their own video modes and aspect ratios.",color=LocalTokens.current.muted,fontSize=12.sp)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Phone screen")
            val choice=selected?.let {settings.values["phone_screen_${it.key}"]} ?: "on"
            Text(managed.message,fontSize=16.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("on" to "Keep on","dim" to "Dim phone","off" to "Turn phone screen off").forEach {(value,label) ->
                    ConsoleButton(label,{selected?.let {manager?.choosePhoneMode(it.key,value)}},primary=choice==value,
                        enabled=manager!=null && (value=="on" || (selected!=null && !selected.simulated && managed.controlsReady && (value!="off" || managed.bridgeReady))),modifier=Modifier.semanticsLabel("Phone screen: $label").semantics {this.selected=choice==value})
                }
            }
            if(!managed.armed && choice!="on" && selected!=null)ConsoleButton("Activate for this connection",{manager?.activatePhoneMode()},enabled=managed.controlsReady && (choice!="off" || managed.bridgeReady))
            ConsoleButton("Restore phone screen",{manager?.restorePhone()})
            ConsoleButton("Use phone · safe recovery",{manager?.recoverToPhone()})
            Text("Dim phone uses a black, touch-to-restore overlay. True panel off requires the optional ADB display helper. Both restore on HDMI loss; activate again after reconnecting or restarting RetrOS.",color=LocalTokens.current.muted,fontSize=13.sp)
            Text(if(managed.bridgeReady)"ADB display helper connected · internal panel only" else "ADB display helper not connected",color=LocalTokens.current.muted,fontSize=12.sp)
            if(!managed.controlsReady)ConsoleButton("Enable display & controller controls",{runCatching {context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))}.onFailure {vm.notify("Open Android Accessibility settings and enable RetrOS controller return.")}})
            Text("Phone controls use the optional RetrOS accessibility service. It does not read screen contents. Display mode and emulator setup remain separate.",color=LocalTokens.current.muted,fontSize=12.sp)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Games")
            SettingToggle("Games follow output","Launch games on the output selected above.",settings.values["games_follow_display"]!="false") {vm.option("games_follow_display",it.toString())}
            SettingToggle("Low-refresh HDMI audio fix","For RetroArch 1.22.2 on 24–30 Hz output: disable VSync to keep game speed and sound correct. Restores your previous VSync setting on the next launch on other screens. Requires automatic RetroArch setup and its linked cores folder.",settings.values[org.retros.console.emulator.RetroArchDisplayTiming.OPTION]!="false") {vm.option(org.retros.console.emulator.RetroArchDisplayTiming.OPTION,it.toString())}
            Text("This does not increase the TV refresh rate; motion can remain uneven. Quit and relaunch after changing displays. Audio, shaders and game overrides remain as configured in RetroArch.",color=LocalTokens.current.muted,fontSize=12.sp)
            Text("Quit a running emulator before changing screens. Games keep their own orientation, brightness and aspect ratio.",color=LocalTokens.current.muted,fontSize=13.sp)
            Text(if(android.os.Build.MANUFACTURER.equals("OPPO",true))
                "For a camera bar on HDMI: Android Display & brightness → Full screen for apps → Customise apps → select the emulator → Show front camera. This setting also applies when that emulator runs on the phone."
                else "If an emulator reserves camera space on HDMI, check Android's per-app full-screen settings. Emulator cutout options may also be needed; support varies by device.",color=LocalTokens.current.muted,fontSize=13.sp)
            val context=LocalContext.current
            ConsoleButton("Android display settings",{runCatching {context.startActivity(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS))}.onFailure {vm.notify("Open Android Settings → Display to configure full-screen apps.")}})
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Frontend layout")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Automatic","landscape" to "Landscape","portrait" to "Portrait").forEach {(value,label) ->
                    ConsoleButton(label,{vm.option("display_orientation",value)},primary=orientation==value,modifier=Modifier.semanticsLabel("Orientation: $label").semantics {this.selected=orientation==value})
                }
            }
            SettingSlider("Screen margins",settings.theme.safeArea.toFloat(),0f..48f,{vm.theme(settings.theme.copy(safeArea=it.toInt()))},"${settings.theme.safeArea} dp",increment=1f)
            SettingSlider("Text size",settings.theme.textScale,.85f..1.4f,{vm.theme(settings.theme.copy(textScale=it))})
            Text("External screens use the full display without reserving phone camera space.",color=LocalTokens.current.muted,fontSize=13.sp)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Brightness & power")
            SettingToggle("Use system brightness","Follow the device brightness setting.",settings.values["screen_brightness"].isNullOrBlank()) {vm.option("screen_brightness",if(it) "" else ".5")}
            if(!settings.values["screen_brightness"].isNullOrBlank()) SettingSlider("RetrOS brightness",settings.values["screen_brightness"]?.toFloatOrNull()?.coerceIn(.05f,1f) ?: .5f,.05f..1f,{vm.option("screen_brightness",it.toString())})
            SettingToggle("Keep screen awake","While RetrOS is visible.",settings.values["keep_awake"]=="true") {vm.option("keep_awake",it.toString())}
            Text("External monitors may use their own brightness controls. Game brightness and aspect ratio are set inside each emulator.",color=LocalTokens.current.muted,fontSize=13.sp)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Emulator display profiles")
            Text("Output and phone-screen preferences are applied at launch. Native fullscreen, rendering resolution and game overrides stay in each emulator.",color=LocalTokens.current.muted,fontSize=13.sp)
        }}
        items(org.retros.console.emulator.ProviderCatalog.all.distinctBy {it.packageName},key={"display-profile:${it.id}"}) {provider ->Panel(Modifier.fillMaxWidth()) {
            Text(provider.name,fontSize=18.sp)
            val route=settings.values["emulator_output_${provider.packageName}"] ?: "follow"
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("follow" to "Follow output","external" to "External screen","phone" to "Phone","system" to "Runtime choice").forEach {(value,label) ->
                    ConsoleButton(label,{vm.option("emulator_output_${provider.packageName}",value)},primary=route==value,modifier=Modifier.semanticsLabel("${provider.name} output: $label").semantics {this.selected=route==value})
                }
            }
            val phone=settings.values["emulator_phone_${provider.packageName}"] ?: "inherit"
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("inherit" to "Phone: inherit","on" to "Phone: keep on","dim" to "Phone: dim","off" to "Phone: off").forEach {(value,label)->
                    ConsoleButton(label,{vm.option("emulator_phone_${provider.packageName}",value)},primary=phone==value,enabled=value!="off" || managed.bridgeReady,modifier=Modifier.semanticsLabel("${provider.name} $label").semantics {this.selected=phone==value})
                }
            }
        }}
    }
}
