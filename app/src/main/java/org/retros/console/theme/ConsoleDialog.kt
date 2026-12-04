package org.retros.console.theme

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.retros.console.input.AxisNavigator
import org.retros.console.input.consoleKeyEvent
import kotlin.math.abs

@Composable private fun externalDialogOutput(): Boolean {
    // The owner already has a display before a newly-created dialog view is attached.
    val display=androidx.activity.compose.LocalActivity.current?.window?.decorView?.display
    return display?.let {
        org.retros.console.frontend.presentationDisplay(it.displayId,it.flags)
    }==true
}

internal fun applyDialogDisplay(window: Window,external: Boolean) {
    if(android.os.Build.VERSION.SDK_INT>=30) {
        val cutout=if(external) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        if(window.attributes.layoutInDisplayCutoutMode!=cutout)window.attributes=window.attributes.apply {layoutInDisplayCutoutMode=cutout}
    }else if(android.os.Build.VERSION.SDK_INT>=28) {
        window.attributes=window.attributes.apply {layoutInDisplayCutoutMode=if(external)android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT}
    }
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,!external)
    if(external)androidx.core.view.WindowInsetsControllerCompat(window,window.decorView).apply {
        hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior=androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

/** Material dialogs are separate Android windows, so Activity input mapping does not reach them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ConsoleDialog(
    onDismissRequest: ()->Unit,
    confirmButton: @Composable ()->Unit,
    modifier: Modifier=Modifier,
    dismissButton: (@Composable ()->Unit)?=null,
    title: (@Composable ()->Unit)?=null,
    text: (@Composable ()->Unit)?=null,
    scrollBody: Boolean=true,
    onMenuKey: (() -> Unit)?=null
) {
    ConsoleOverlay(onDismissRequest,onMenuKey) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp),contentAlignment=androidx.compose.ui.Alignment.Center) {
            Surface(modifier.widthIn(max=560.dp).fillMaxWidth().heightIn(max=maxHeight).semantics {paneTitle="RetrOS dialog"},shape=AlertDialogDefaults.shape,
                color=LocalTokens.current.panel.copy(alpha=.97f),contentColor=LocalTokens.current.text,border=androidx.compose.foundation.BorderStroke(1.dp,LocalTokens.current.border),shadowElevation=8.dp) {
                Column(Modifier.glassLight(AlertDialogDefaults.shape).padding(22.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    title?.let {ProvideTextStyle(MaterialTheme.typography.headlineSmall){it()}}
                    text?.let {val scroll=rememberScrollState();if(scrollBody)org.retros.console.input.ControllerScrollTarget(scroll);Box(Modifier.weight(1f,fill=false).then(if(scrollBody)Modifier.verticalScroll(scroll) else Modifier)){ProvideTextStyle(MaterialTheme.typography.bodyMedium){it()}}}
                    FlowRow(Modifier.fillMaxWidth().arrival(Unit,25),horizontalArrangement=Arrangement.spacedBy(8.dp,androidx.compose.ui.Alignment.End),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        dismissButton?.invoke();confirmButton()
                    }
                }
            }
        }
    }
}

/** Share the display and motion policy while allowing a reader to handle its own controller input. */
@Composable internal fun ConsoleWindow(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val external = externalDialogOutput()
    val density=LocalDensity.current
    val configuration=LocalConfiguration.current
    // Dialog keys its Android window by density. Keep that native density stable while
    // scaling only its contents, so controller adjustment does not recreate the window.
    CompositionLocalProvider(LocalDensity provides Density(configuration.densityDpi/160f,configuration.fontScale)) {
        Dialog(onDismissRequest, properties=DialogProperties(usePlatformDefaultWidth=false, decorFitsSystemWindows=!external)) {
            val window=(LocalView.current.parent as? DialogWindowProvider)?.window
            val animations=if(LocalMotion.current.animated) org.retros.console.R.style.RetrosMenuMotion else 0
            DisposableEffect(window,external) {
                window?.let {applyDialogDisplay(it,external)}
                onDispose {}
            }
            androidx.compose.runtime.SideEffect {
                if(window!=null && window.attributes.windowAnimations!=animations)window.setWindowAnimations(animations)
            }
            CompositionLocalProvider(LocalDensity provides density,org.retros.console.input.LocalControllerScrollPriority provides (org.retros.console.input.LocalControllerScrollPriority.current+100),content=content)
        }
    }
}

/** Custom menu layout with the same controller routing as standard dialogs. */
@Composable fun ConsoleOverlay(onDismissRequest: () -> Unit, onMenuKey: (() -> Unit)?, content: @Composable () -> Unit) {
    ConsoleWindow(onDismissRequest) {
        DialogInput(onMenuKey)
        val edge=org.retros.console.frontend.externalControlEdge(externalDialogOutput())
        if(edge==0.dp)ConsoleInitialFocus(content)
        else BoxWithConstraints(contentAlignment=androidx.compose.ui.Alignment.Center) {
            // Floating windows stay centred. Only a dialog large enough to meet a reserved
            // physical edge needs a smaller scrollable content area.
            Box(Modifier.sizeIn(maxWidth=(maxWidth-edge*2).coerceAtLeast(1.dp),maxHeight=(maxHeight-edge*2).coerceAtLeast(1.dp))) {
                ConsoleInitialFocus(content)
            }
        }
    }
}

@Composable private fun DialogInput(onMenuKey: (() -> Unit)?) {
    val window=(LocalView.current.parent as? DialogWindowProvider)?.window
    val owner=androidx.activity.compose.LocalActivity.current
    val activity=owner as? org.retros.console.MainActivity
    val native=owner as? org.retros.console.emulation.runtime.NativeGameActivity
    val menu=androidx.compose.runtime.rememberUpdatedState(onMenuKey)
    DisposableEffect(window,activity,native) {
        if(window!=null)activity?.controllerDialog(window,true)
        if(window!=null)native?.controllerDialog(window,true)
        val previous=window?.callback
        val mapped=if(window!=null && previous!=null) DialogNavigationCallback(previous,native) {menu.value}.also {window.callback=it} else null
        onDispose { if(window!=null && mapped!=null && window.callback===mapped) window.callback=previous; if(window!=null){activity?.controllerDialog(window,false);native?.controllerDialog(window,false)} }
    }
}

private class DialogNavigationCallback(private val delegate: Window.Callback,private val native: org.retros.console.emulation.runtime.NativeGameActivity?,private val menu: () -> (() -> Unit)?): Window.Callback by delegate {
    private val axis=AxisNavigator()
    private val axisClicks=org.retros.console.input.NativeMenuAxisClicks()
    private var deviceId: Int?=null
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        axis.reset();axisClicks.reset();org.retros.console.input.ControllerPageScroll.reset();delegate.onWindowFocusChanged(hasFocus)
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if(event.action==KeyEvent.ACTION_DOWN)org.retros.console.input.ControllerPageScroll.reset()
        if(org.retros.console.input.NativePadCapture.key(event))return true
        if(org.retros.console.input.ControllerBindings.captureEvent(event))return true
        val action=menu()
        if(action!=null && org.retros.console.frontend.quickMenuKey(event.keyCode)) {if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0)action();return true}
        val mapped=if(native!=null)native.controllerMenuKey(event) ?: return true else event
        return consoleKeyEvent(mapped)?.let(delegate::dispatchKeyEvent) ?: true
    }
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(org.retros.console.input.NativePadCapture.motion(event))return true
        if(org.retros.console.input.ControllerPageScroll.motion(event))return true
        if(event.source and InputDevice.SOURCE_JOYSTICK!=InputDevice.SOURCE_JOYSTICK || event.action!=MotionEvent.ACTION_MOVE) return delegate.dispatchGenericMotionEvent(event)
        if(deviceId!=event.deviceId) {axis.reset();axisClicks.reset();deviceId=event.deviceId}
        val custom=native?.controllerMenuMotion(event)
        val x=custom?.first ?: (event.getAxisValue(MotionEvent.AXIS_HAT_X).takeIf {abs(it)>.2f} ?: event.getAxisValue(MotionEvent.AXIS_X))
        val y=custom?.second ?: (event.getAxisValue(MotionEvent.AXIS_HAT_Y).takeIf {abs(it)>.2f} ?: event.getAxisValue(MotionEvent.AXIS_Y))
        axis.update(x,y,event.eventTime)?.let {code ->
            delegate.dispatchKeyEvent(KeyEvent(event.eventTime,event.eventTime,KeyEvent.ACTION_DOWN,code,0,0,event.deviceId,0,0,InputDevice.SOURCE_DPAD))
            delegate.dispatchKeyEvent(KeyEvent(event.eventTime,event.eventTime,KeyEvent.ACTION_UP,code,0,0,event.deviceId,0,0,InputDevice.SOURCE_DPAD))
        }
        axisClicks.update(native?.controllerMenuAxisButtons(event).orEmpty()).forEach {code ->
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                consoleKeyEvent(KeyEvent(action,code))?.let(delegate::dispatchKeyEvent)
        }
        return true
    }
}

/** Single-line editors retain left/right caret movement; vertical arrows navigate the console. */
fun Modifier.consoleTextNavigation(): Modifier = composed {
    val focus=LocalFocusManager.current
    onPreviewKeyEvent {event ->
        if(event.type!=KeyEventType.KeyDown) false
        else when(event.key) {
            Key.DirectionDown -> focus.moveFocus(FocusDirection.Down)
            Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
            else -> false
        }
    }
}
