package org.retros.console.display

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.Window
import org.retros.console.MainActivity
import org.retros.console.input.PhysicalControllers
import java.lang.ref.WeakReference

internal fun resolvedSystemHome(context: android.content.Context)=
    context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),PackageManager.MATCH_DEFAULT_ONLY)
        ?.takeIf {it.match>0 && it.activityInfo?.packageName !in setOf("android",context.packageName)}
        ?.activityInfo?.takeIf {it.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0}
        ?.let {android.content.ComponentName(it.packageName,it.name)}

/** One fresh phone-HOME event may recover one external focus-loss episode. */
internal class ControllerFocusPolicy {
    private var lostAt: Long?=null
    private var homeAt: Long?=null
    private var blocked=false
    private var attempted=false
    private var previousAttempt: Long?=null
    fun focused() {lostAt=null;homeAt=null;blocked=false;attempted=false}
    fun lost(now: Long) {if(lostAt==null){lostAt=now;homeAt=null;attempted=false}}
    fun cancel() {homeAt=null;blocked=true}
    fun home(now: Long) {if(!blocked && !attempted && lostAt?.let {now-it in 0..2500}==true)homeAt=now}
    fun attempt(now: Long,safe: Boolean): Boolean {
        val home=homeAt ?: return false
        if(!safe){cancel();return false}
        if(blocked || attempted || now-home !in 500..1500 || lostAt?.let {now-it in 0..4000}!=true)return false
        if(previousAttempt?.let {now-it<5000}==true){cancel();return false}
        attempted=true;homeAt=null;previousAttempt=now;return true
    }
}

/** Public own-task recovery only. No key interception, injection or foreign task manipulation. */
internal class ControllerFocusRecovery(private val owner: MainActivity) {
    private val handler=Handler(Looper.getMainLooper())
    private val policy=ControllerFocusPolicy()
    private val dialogs=mutableListOf<WeakReference<Window>>()
    private var resumed=false
    private var enabled=true
    private var runtime=false
    private var service=false
    private var top=false
    private var attempts=0
    private var confirmed=0
    private var awaitingFocus=false
    private var deliberateLeave=false
    private var lastLossDisplay=-1
    private var homeEvents=0
    private var lastEvent="none"
    private fun modalOpen(): Boolean {dialogs.removeAll {it.get()==null};return dialogs.isNotEmpty()}
    private fun externalId()=owner.window.decorView.display?.takeIf {it.displayId>0 && it.isValid}?.displayId ?: -1
    private fun padConnected()=InputDevice.getDeviceIds().asIterable().mapNotNull {InputDevice.getDevice(it)}.any {PhysicalControllers.isGamepad(it.sources,it.isVirtual)}
    private fun safe()=enabled && resumed && service && !runtime && !owner.gameLaunchPending() && !modalOpen() && !owner.isFinishing && !owner.isDestroyed &&
        externalId()==lastLossDisplay && externalId()>0 && !owner.hasWindowFocus() &&
        owner.getSystemService(PowerManager::class.java).isInteractive && !owner.getSystemService(KeyguardManager::class.java).isKeyguardLocked && padConnected()
    private val recover=Runnable {
        val task=runCatching {owner.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
            @Suppress("DEPRECATION") val id=if(android.os.Build.VERSION.SDK_INT>=29)it.taskInfo.taskId else it.taskInfo.id
            id==owner.taskId && it.taskInfo.topActivity==owner.componentName
        }}.getOrNull()
        if(!policy.attempt(SystemClock.uptimeMillis(),safe() && task!=null))return@Runnable
        attempts++;awaitingFocus=true
        // This can silently be declined by Android. Only a later focus callback counts as success.
        if (!ConsoleDock.focusTask(owner,task ?: return@Runnable,owner.componentName)) awaitingFocus=false
        handler.postDelayed({awaitingFocus=false},1500)
    }
    fun resume() {resumed=true;if(owner.hasWindowFocus())windowFocus(true)}
    fun pause() {resumed=false;cancel()}
    fun topResumed(value: Boolean) {top=value}
    fun windowFocus(focused: Boolean) {
        if(focused){if(awaitingFocus)confirmed++;awaitingFocus=false;deliberateLeave=false;lastLossDisplay=-1;policy.focused();handler.removeCallbacks(recover)}
        else if(resumed && externalId()>0 && !modalOpen()) {lastLossDisplay=externalId();policy.lost(SystemClock.uptimeMillis())}
    }
    fun configure(allowed: Boolean,runtimeActive: Boolean,serviceConnected: Boolean) {
        val wasAvailable=enabled && !runtime && service
        enabled=allowed;runtime=runtimeActive;service=serviceConnected
        if(!enabled || runtime || !service || (lastLossDisplay>0 && externalId()!=lastLossDisplay))cancel()
        else if(!wasAvailable && owner.hasWindowFocus() && !deliberateLeave)windowFocus(true)
    }
    fun controllerConnected() {if(resumed && enabled && service && !runtime && owner.hasWindowFocus() && !deliberateLeave)windowFocus(true)}
    fun userLeave() {deliberateLeave=true;cancel()}
    fun dialog(window: Window,attached: Boolean) {
        dialogs.removeAll {it.get()==null || it.get()===window}
        if(attached)dialogs.add(WeakReference(window))
        cancel()
        if(!attached && owner.hasWindowFocus())windowFocus(true)
    }
    fun event(pkg: String?,clazz: String?,displayId: Int?,fullScreen: Boolean,contentChanges: Int,eventTime: Long) {
        if(pkg==owner.packageName)return // Own pane notifications cannot authorize recovery.
        // The Home role can change while this activity remains alive.
        val launcher=resolvedSystemHome(owner)
        val exactHome=launcher!=null && pkg==launcher.packageName && clazz==launcher.className && displayId==0 && fullScreen && contentChanges==0
        lastEvent=if(exactHome)"phone-home" else if(pkg==launcher?.packageName)"home-metadata-mismatch" else "foreign"
        if(exactHome && SystemClock.uptimeMillis()-eventTime in 0..500 && safe()) {
            homeEvents++;policy.home(eventTime);handler.removeCallbacks(recover);handler.postDelayed(recover,650)
        }else cancel()
    }
    fun cancel() {policy.cancel();handler.removeCallbacks(recover);awaitingFocus=false}
    fun destroy(){cancel();handler.removeCallbacksAndMessages(null);dialogs.clear()}
    fun diagnostic()="Controller focus: external=${externalId()}; window=${owner.hasWindowFocus()}; top=$top; homeEvents=$homeEvents; lastEvent=$lastEvent; attempts=$attempts; confirmed=$confirmed"
}
