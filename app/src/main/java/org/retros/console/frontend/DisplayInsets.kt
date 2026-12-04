package org.retros.console.frontend

import android.content.Context
import android.content.res.Resources
import android.database.ContentObserver
import android.view.Display
import android.view.InputDevice
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.ceil

// Presentation outputs use the complete screen, independently of the phone's cutout.
// The built-in phone display retains its normal safe drawing area.
internal fun presentationDisplay(displayId: Int,flags: Int)=
    displayId!=Display.DEFAULT_DISPLAY && flags and Display.FLAG_PRESENTATION!=0

internal fun frontendInsets(ignorePhoneCutout: Boolean,safeDrawing: WindowInsets,systemBars: WindowInsets,ime: WindowInsets)=
    if(ignorePhoneCutout) systemBars.union(ime) else safeDrawing

private const val NAVIGATION_MODE = "navigation_mode"
private const val ANDROID_BUTTON_NAVIGATION = 0

/** In gesture mode ColorOS 13 can consume external touches in a strip measured in handset dp.
 * Stock three-button navigation delivers the same pixels to the application's input queue. */
internal fun externalControlEdgePx(presentation:Boolean,oppoAndroid13:Boolean,hasExternalTouch:Boolean,
    externalCutoutTop:Int,phoneDensity:Float,navigationMode:Int?):Int {
    if(!presentation || !oppoAndroid13 || !hasExternalTouch || navigationMode==ANDROID_BUTTON_NAVIGATION ||
        externalCutoutTop<=0 || !phoneDensity.isFinite() || phoneDensity<=0f)return 0
    return ceil(24f*phoneDensity).toInt()
}

private fun readNavigationMode(context: Context, phone: Resources?): Int? {
    val setting = runCatching { Settings.Secure.getInt(context.contentResolver, NAVIGATION_MODE) }.getOrNull()
    if (setting != null && setting >= 0) return setting
    // Some builds expose the active navigation overlay through phone resources only.
    val res = phone ?: return null
    val id = res.getIdentifier("config_navBarInteractionMode", "integer", "android")
    return if (id == 0) null else runCatching { res.getInteger(id) }.getOrNull()
}

@Composable private fun rememberNavigationMode(context: Context, phone: Resources?): Int? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var mode by remember(context, phone) { mutableStateOf(readNavigationMode(context, phone)) }
    DisposableEffect(context, phone, lifecycle) {
        fun refresh() { mode = readNavigationMode(context, phone) }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        val resolver = context.contentResolver
        val registered = runCatching {
            resolver.registerContentObserver(Settings.Secure.getUriFor(NAVIGATION_MODE), false, observer)
        }.isSuccess
        val onResume = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        lifecycle.addObserver(onResume)
        refresh()
        onDispose {
            lifecycle.removeObserver(onResume)
            if (registered) resolver.unregisterContentObserver(observer)
        }
    }
    return mode
}

@Composable internal fun externalControlEdge(presentation:Boolean):Dp {
    val affected=Build.VERSION.SDK_INT==33 && Build.MANUFACTURER.equals("OPPO",ignoreCase=true)
    if(!presentation || !affected)return 0.dp
    val density=LocalDensity.current
    val cutoutTop=WindowInsets.displayCutout.getTop(density)
    if(cutoutTop<=0)return 0.dp
    val context=LocalContext.current
    val devices=remember(context){context.getSystemService(InputManager::class.java)}
    fun connected()=devices.inputDeviceIds.any {id->devices.getInputDevice(id)?.let {
        Build.VERSION.SDK_INT>=29 && !it.isVirtual && it.isExternal && it.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)
    }==true}
    var hasTouch by remember(devices){mutableStateOf(connected())}
    DisposableEffect(devices) {
        val listener=object:InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id:Int){hasTouch=connected()}
            override fun onInputDeviceChanged(id:Int){hasTouch=connected()}
            override fun onInputDeviceRemoved(id:Int){hasTouch=connected()}
        }
        devices.registerInputDeviceListener(listener,null)
        hasTouch=connected()
        onDispose {devices.unregisterInputDeviceListener(listener)}
    }
    if(!hasTouch)return 0.dp
    val phone=remember(context,LocalConfiguration.current) {
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.let {
            context.createDisplayContext(it).resources
        }
    }
    val navigationMode=rememberNavigationMode(context,phone)
    val edge=externalControlEdgePx(presentation,affected,hasTouch,cutoutTop,phone?.displayMetrics?.density ?: 0f,navigationMode)
    return with(density){edge.toDp()}
}
