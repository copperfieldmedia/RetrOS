package org.retros.console.display

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.Display

data class DisplayOutput(val id: Int,val name: String,val key: String=name,val modes: List<DisplayModeSpec> = emptyList(),val currentMode: Int=0,val simulated: Boolean=false)

internal fun preferredDisplay(preference: String,current: Int,external: List<DisplayOutput>): Int {
    if(preference=="phone")return Display.DEFAULT_DISPLAY
    val candidates=external.filter {when {
        preference.startsWith("external-key:") -> it.key==preference.removePrefix("external-key:")
        preference.startsWith("external:") -> it.name==preference.removePrefix("external:")
        else -> true
    }}.map {it.id}
    val available = candidates.ifEmpty { external.filterNot { it.simulated }.map { it.id } }
    return current.takeIf {it in available} ?: available.minOrNull() ?: Display.DEFAULT_DISPLAY
}

class DisplayLaunchException(cause: SecurityException?=null): IllegalStateException(
    if(cause==null) "Android could not open this game on the selected display. Reconnect the screen, choose Phone in Display settings, or turn off Games follow output."
    else "Android refused this game launch. Check the selected output in Display settings and the emulator's permission to read your game folder. Reconnect the screen, choose Phone, or turn off Games follow output if needed.",
    cause
)

/** Shared by the frontend and external execution providers. No foreign window flags or task clearing. */
object DisplayRouting {
    fun outputs(context: Context): List<DisplayOutput> {
        if(!context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))return emptyList()
        return context.getSystemService(DisplayManager::class.java).getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filter {it.isValid && it.displayId!=Display.DEFAULT_DISPLAY && it.flags and Display.FLAG_PRIVATE==0}
            .map {display ->
                val modes=display.supportedModes.map {DisplayModeSpec(it.modeId,it.physicalWidth,it.physicalHeight,it.refreshRate)}
                val product=if(Build.VERSION.SDK_INT>=31)runCatching {display.deviceProductInfo?.let {"${it.manufacturerPnpId}:${it.productId}:${it.name}"}}.getOrNull() else null
                DisplayOutput(display.displayId,display.name,displayIdentity(display.name,product,modes),modes,display.mode.modeId,display.name.startsWith("RetrOS simulation"))
            }
    }

    fun gameTarget(activity: Activity,intent: Intent,settings: Map<String,String>): Int? {
        val resolved=runtimeDisplayOptions(settings,intent.component?.packageName ?: intent.`package`.orEmpty())
        if(resolved["games_follow_display"]=="false")return null
        val current=activity.window.decorView.display?.displayId ?: Display.DEFAULT_DISPLAY
        return preferredDisplay(resolved["display_output"] ?: "auto",current,outputs(activity))
    }
    fun gameOptions(activity: Activity,intent: Intent,settings: Map<String,String>): Bundle? {
        val target=gameTarget(activity,intent,settings)
        val animate=settings["frontend.launchMotion"]=="true" && android.animation.ValueAnimator.areAnimatorsEnabled()
        if(target==null && !animate)return null
        if(target!=null && target!=Display.DEFAULT_DISPLAY && Build.VERSION.SDK_INT>=29 && !activity.getSystemService(ActivityManager::class.java).isActivityStartAllowedOnDisplay(activity,target,intent))
            throw DisplayLaunchException()
        val options=if(animate)ActivityOptions.makeCustomAnimation(activity,org.retros.console.R.anim.console_game_enter,org.retros.console.R.anim.console_game_leave_frontend) else ActivityOptions.makeBasic()
        if(target!=null)options.setLaunchDisplayId(target)
        return options.toBundle()
    }
}
