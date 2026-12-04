package org.retros.console.frontend

import android.media.AudioManager
import android.view.WindowManager
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import org.retros.console.AppViewModel
import org.retros.console.data.Settings
import org.retros.console.theme.*
import kotlinx.coroutines.delay

fun quickMenuKey(code: Int)=org.retros.console.input.ControllerBindings.menu(code)

@Composable fun FrontendWindowSettings(settings: Settings,presentationOutput: Boolean=false) {
    val window=androidx.activity.compose.LocalActivity.current?.window ?: return
    val brightness=settings.values["screen_brightness"]?.toFloatOrNull()?.coerceIn(.05f,1f) ?: -1f
    SideEffect {
        val attributes=window.attributes
        var changed=attributes.screenBrightness!=brightness
        attributes.screenBrightness=brightness
        if(android.os.Build.VERSION.SDK_INT>=30) {
            val cutout=if(presentationOutput)WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            changed=changed || attributes.layoutInDisplayCutoutMode!=cutout
            attributes.layoutInDisplayCutoutMode=cutout
        }
        if(changed)window.attributes=attributes
        val keep=settings.values["keep_awake"]=="true"
        if((attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON!=0)!=keep) {
            if(keep)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

@Composable fun QuickMenu(vm: AppViewModel,settings: Settings,close: ()->Unit,open: (String)->Unit) {
    val bindings by org.retros.console.input.ControllerBindings.config.collectAsState()
    val context=LocalContext.current
    val audio=remember {context.getSystemService(AudioManager::class.java)}
    val max=remember {audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}
    var volume by remember {mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC))}
    var brightness by remember(settings.values["screen_brightness"]) {mutableFloatStateOf(settings.values["screen_brightness"]?.toFloatOrNull() ?: .5f)}
    LaunchedEffect(Unit) {while(true) {volume=audio.getStreamVolume(AudioManager.STREAM_MUSIC);delay(400)}}
    fun volumeTo(value: Int) {runCatching {audio.setStreamVolume(AudioManager.STREAM_MUSIC,value.coerceIn(0,max),0);volume=audio.getStreamVolume(AudioManager.STREAM_MUSIC)}.onFailure {vm.notify("Volume is controlled by this device.")}}
    val sound: @Composable () -> Unit = {
        MenuSection {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text("Media volume",fontSize=14.sp,fontWeight=FontWeight.Medium)
                Text("${if(max>0)volume*100/max else 0}%",color=LocalTokens.current.accentText,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ActionControl("Volume −",Icons.Outlined.VolumeDown,{volumeTo(volume-1)},Modifier.weight(1f),enabled=!audio.isVolumeFixed && volume>0,iconOnly=true)
                ActionControl("Mute",Icons.Outlined.VolumeOff,{volumeTo(0)},Modifier.weight(1f),enabled=!audio.isVolumeFixed && volume>0,iconOnly=true)
                ActionControl("Volume +",Icons.Outlined.VolumeUp,{volumeTo(volume+1)},Modifier.weight(1f),enabled=!audio.isVolumeFixed && volume<max,iconOnly=true)
            }
        }
    }
    val display: @Composable () -> Unit = {
        MenuSection {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("RetrOS brightness",fontSize=14.sp,fontWeight=FontWeight.Medium)
                    Text(if(settings.values["screen_brightness"].isNullOrBlank()) "System default" else "${(brightness*100).toInt()}%",fontSize=12.sp,color=LocalTokens.current.muted)
                }
                ActionControl("Use system brightness",Icons.Outlined.BrightnessAuto,{vm.option("screen_brightness","")},Modifier.width(48.dp),active=settings.values["screen_brightness"].isNullOrBlank(),iconOnly=true)
            }
            ControllerSlider("RetrOS brightness",brightness,{brightness=it},.05f..1f,onFinished={vm.option("screen_brightness",brightness.toString())})
            InterfaceSizeControl(vm,settings)
        }
    }
    val switches: @Composable () -> Unit = {
        MenuSection {
            MenuToggle("Keep screen awake",Icons.Outlined.WbSunny,settings.values["keep_awake"]=="true") {vm.option("keep_awake",it.toString())}
            HorizontalDivider(color=LocalTokens.current.border)
            MenuToggle("Reduce motion",Icons.Outlined.Animation,settings.theme.reducedMotion) {vm.theme(settings.theme.copy(reducedMotion=it))}
        }
    }
    val shortcuts: @Composable () -> Unit = {
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            val destinations=listOf(
                "Display" to Icons.Outlined.Tv, "Controllers" to Icons.Outlined.SportsEsports,
                "Appearance" to Icons.Outlined.Palette, "Pause controls" to Icons.Outlined.PauseCircleOutline,
                "Batch artwork" to Icons.Outlined.ImageSearch, "Console mode" to Icons.Outlined.Home)
            destinations.chunked(2).forEach { pair ->
                Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (label,icon)->MenuShortcut(label,icon,{close();open(label)},Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
    ConsoleOverlay(close,close) {
        val t=LocalTokens.current
        val dialog=(LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {dialog?.let {
            val brightness=settings.values["screen_brightness"]?.toFloatOrNull()?.coerceIn(.05f,1f) ?: -1f
            if(it.attributes.screenBrightness!=brightness)it.attributes=it.attributes.apply {screenBrightness=brightness}
        }}
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp),contentAlignment=Alignment.Center) {
            val wide=maxWidth>=530.dp
            Surface(Modifier.widthIn(max=760.dp).fillMaxWidth().heightIn(max=maxHeight),shape=RoundedCornerShape(24.dp),
                color=t.background,contentColor=t.text,border=BorderStroke(1.dp,t.border),shadowElevation=16.dp) {
                Column {
                    Row(Modifier.fillMaxWidth().background(t.elevated).glassLight(RoundedCornerShape(8.dp)).padding(horizontal=20.dp,vertical=11.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.Tune,null,Modifier.size(24.dp),t.accentText)
                        Text("Quick menu",Modifier.weight(1f),fontSize=22.sp,fontWeight=FontWeight.SemiBold)
                        Text(org.retros.console.input.ControllerBindings.label(bindings.menu),Modifier.border(1.dp,t.border,RoundedCornerShape(8.dp)).padding(horizontal=10.dp,vertical=6.dp),color=t.muted,fontSize=12.sp)
                    }
                    val menuScroll=rememberScrollState()
                    org.retros.console.input.ControllerScrollTarget(menuScroll)
                    Column(Modifier.weight(1f,fill=false).arrival(Unit,20).verticalScroll(menuScroll).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(wide) Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {sound();display()}
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {shortcuts();switches()}
                        } else {shortcuts();sound();display();switches()}
                    }
                    HorizontalDivider(color=t.border)
                    Row(Modifier.fillMaxWidth().arrival(Unit,40).padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("${org.retros.console.input.ControllerBindings.label(bindings.back)}  Back",color=t.muted,fontSize=12.sp)
                        ConsoleButton("Close",close,Modifier.widthIn(min=112.dp),primary=true)
                    }
                }
            }
        }
    }
}

@Composable private fun MenuSection(content: @Composable ColumnScope.() -> Unit) {
    val t=LocalTokens.current
    val shape=RoundedCornerShape(16.dp)
    Surface(Modifier.fillMaxWidth().glassSurface(shape,t.panel),shape=shape,color=androidx.compose.ui.graphics.Color.Transparent,contentColor=t.text,border=BorderStroke(1.dp,t.border.copy(alpha=.7f))) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
}

@Composable private fun MenuToggle(label: String,icon: ImageVector,value: Boolean,change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(icon,null,Modifier.size(18.dp),LocalTokens.current.muted)
        Text(label,Modifier.weight(1f),fontSize=13.sp,fontWeight=FontWeight.Medium)
        ConsoleSwitch(label,value,change)
    }
}

@Composable private fun MenuShortcut(label: String,icon: ImageVector,click: () -> Unit,modifier: Modifier) {
    val t=LocalTokens.current
    val source=remember {MutableInteractionSource()}
    val focused by source.collectIsFocusedAsState()
    val shape=RoundedCornerShape(14.dp)
    Surface(onClick=soundedAction(click),modifier=modifier.pressResponse(source).heightIn(min=46.dp).consoleFocusOutline(focused,shape)
        .glassSurface(shape,if(focused)t.elevated else t.panel),shape=shape,color=androidx.compose.ui.graphics.Color.Transparent,contentColor=t.text,
        border=BorderStroke(1.dp,t.border.copy(alpha=.7f)),interactionSource=source) {
        Row(Modifier.padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Icon(icon,null,Modifier.size(18.dp).iconResponse(focused),t.accentText)
            Text(label,fontSize=13.sp,fontWeight=FontWeight.SemiBold,lineHeight=17.sp)
        }
    }
}

@Composable fun PauseControlsScreen(openTouchControls: ()->Unit={}) {
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item {Panel {ConsoleButton("Touch controls",openTouchControls)}}
        item {Panel {Text("RetroArch");Text("Settings → Input → Hotkeys → Menu Toggle (Controller Combo): choose Start + Select, then Save Current Configuration. Tap that combo to open Quick Menu. In RetrOS → Controllers, use a 2s hold for Return to RetrOS. A keyboard normally uses F1. Per-game overrides and Port 1 assignments can change how these work.");Text("Quick Menu provides save/load states and slots, controller remaps, screenshots, shaders and core options. Configure rewind and fast-forward in RetroArch; availability depends on the core. RetroAchievements Hardcore restricts features such as loading states and rewinding.")}}
        item {Panel {Text("PPSSPP");Text("Use Back or the emulator's pause button. Map Pause in its control mapping settings. Save states, speed controls and rewind are managed there; rewind needs a snapshot interval enabled in System settings.")}}
        item {Panel {Text("Other emulators");Text("Use the emulator's own pause menu for save states, graphics, controls and exit. RetrOS cannot pause another app or change its gameplay settings. Brightness and keep-awake here apply only to RetrOS; media volume applies to the device.")}}
    }
}
