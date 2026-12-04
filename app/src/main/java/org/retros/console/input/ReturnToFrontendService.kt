package org.retros.console.input

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import org.retros.console.MainActivity

/** A tested OEM overlay notification is not an application switch. */
object ReturnWindowPolicy {
    fun gameOverlay(pkg: String?,windowClass: String?,fullScreen: Boolean,systemPackage: Boolean)=
        systemPackage && !fullScreen && pkg=="com.oplus.games" && windowClass=="android.widget.FrameLayout"
    fun phoneSidebar(pkg: String?,windowClass: String?,fullScreen: Boolean,systemPackage: Boolean,displayId: Int?)=
        systemPackage && !fullScreen && displayId==0 && pkg=="com.coloros.smartsidebar" && windowClass=="android.view.ViewGroup"
}

/** Process-local arming: never survives a restart or applies to arbitrary apps. */
object ReturnSession {
    var target: String?=null;private set
    private var observed=false
    private var deadline=0L
    var status="Idle";private set
    var resetKeys: (()->Unit)?=null
    val connected=kotlinx.coroutines.flow.MutableStateFlow(false)
    fun clear(reason: String="Idle") {target=null;observed=false;status=reason;resetKeys?.invoke()}
    fun launch(activity: Activity,intent: Intent,settings: Map<String,String> = emptyMap()) {
        val pkg=intent.component?.packageName ?: intent.`package` ?: activity.packageManager.resolveActivity(intent,0)?.activityInfo?.packageName
        clear()
        try {
            val options=org.retros.console.display.DisplayRouting.gameOptions(activity,intent,settings)
            org.retros.console.display.ExternalDisplayManager.from(activity)?.launched(activity,pkg,settings)
            if(ControllerBindings.config.value.returnEnabled && connected.value && pkg!=activity.packageName) {target=pkg;deadline=SystemClock.uptimeMillis()+10000;status="Waiting for launched runtime"}
            try {activity.startActivity(intent,options)}catch(e: SecurityException) {
                // Display availability can change after preflight. A dispatch-time
                // refusal can also concern the ROM grant, so preserve both possibilities.
                if(options!=null)throw org.retros.console.display.DisplayLaunchException(e)
                throw e
            }
        }catch(e: Exception){org.retros.console.display.ExternalDisplayManager.from(activity)?.launchFailed();clear();throw e}
    }
    fun window(pkg: String?,own: String,windowClass: String?=null,fullScreen: Boolean=false,systemPackage: Boolean=false,displayId: Int?=null) {
        if(target==null)return
        if(!observed && SystemClock.uptimeMillis()>=deadline){clear("Launch observation expired");return}
        if(ReturnWindowPolicy.gameOverlay(pkg,windowClass,fullScreen,systemPackage))return
        if(ReturnWindowPolicy.phoneSidebar(pkg,windowClass,fullScreen,systemPackage,displayId))return
        if(pkg==target){if(!observed){observed=true;status="Runtime active";resetKeys?.invoke()};return}
        if(!observed && pkg==own && SystemClock.uptimeMillis()<deadline)return
        clear(if(pkg==own)"Frontend active" else "Another app became active")
    }
    fun active()=target!=null && observed
}

class ReturnToFrontendService: AccessibilityService(),android.hardware.input.InputManager.InputDeviceListener {
    private val handler=Handler(Looper.getMainLooper())
    private val chord=HoldChord()
    private var buttonEdges=0
    private var lastButtonSource=0
    private var returns=0
    private val inputs by lazy {getSystemService(android.hardware.input.InputManager::class.java)}
    private val check=Runnable {
        val c=ControllerBindings.config.value
        if(filterAllowed() && chord.ready(SystemClock.uptimeMillis(),c.combo,c.holdMs)) {
            returns++
            ReturnSession.clear("Returned to frontend")
            val target=org.retros.console.display.ExternalDisplayManager.from(this)?.frontendReturnTarget() ?: 0
            // A runtime may share the frontend's task. Bring the existing frontend
            // forward without finishing the game activities above it.
            val dock=org.retros.console.display.ConsoleDock
            runCatching {startActivity(dock.frontendIntent(this,target),dock.options(target))}
                .onFailure {android.widget.Toast.makeText(this,"Return unavailable. Use the emulator's exit menu.",android.widget.Toast.LENGTH_LONG).show()}
        } else scheduleCheck()
    }
    private fun filterAllowed(): Boolean {
        val c=ControllerBindings.config.value
        return RetroArchInputPolicy.filterKeys(ReturnSession.active(),c.returnEnabled,ReturnSession.target,RetroArchInputPolicy.nativeExit(c.retroArchReturn))
    }
    private fun updateKeyFilter() {
        val info=serviceInfo ?: android.accessibilityservice.AccessibilityServiceInfo()
        val flag=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        val flags=if(filterAllowed())info.flags or flag else info.flags and flag.inv()
        if(info.flags!=flags){info.flags=flags;serviceInfo=info}
    }
    private fun reset() {handler.removeCallbacks(check);chord.reset();updateKeyFilter()}
    private fun scheduleCheck() {
        handler.removeCallbacks(check)
        val c=ControllerBindings.config.value
        if(filterAllowed()) {
            chord.nextCheckDelay(SystemClock.uptimeMillis(),c.combo,c.holdMs)?.let {handler.postDelayed(check,it)}
        }
    }
    override fun onServiceConnected() {ReturnSession.clear();ReturnSession.resetKeys=::reset;reset();ReturnSession.connected.value=true;inputs.registerInputDeviceListener(this,handler);org.retros.console.display.ExternalDisplayManager.from(this)?.attach(this)}
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if(event?.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg=event.packageName?.toString()
            val displayManager=org.retros.console.display.ExternalDisplayManager.from(this)
            val windowClass=event.className?.toString()
            // Only our active, non-focusable phone overlay is exempt. Ordinary
            // frontend windows must still disarm an in-game return session.
            if(pkg==packageName && windowClass==org.retros.console.display.ExternalDisplayManager.BLACKOUT_CLASS && displayManager?.activeBlackout()==true)return
            val systemPackage=pkg in setOf("com.oplus.games","com.coloros.smartsidebar") && runCatching {packageManager.getApplicationInfo(pkg!!,0).flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0}.getOrDefault(false)
            val observedDisplay=if(android.os.Build.VERSION.SDK_INT>=33)event.displayId else null
            displayManager?.foregroundWindow(pkg,windowClass,event.isFullScreen,systemPackage,observedDisplay,event.contentChangeTypes,event.eventTime)
            ReturnSession.window(pkg,packageName,event.className?.toString(),event.isFullScreen,systemPackage,observedDisplay)
        }
    }
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if(event.keyCode in ControllerBindings.buttons){buttonEdges++;lastButtonSource=event.source}
        val c=ControllerBindings.config.value
        if(!filterAllowed()){reset();return false}
        if(event.keyCode in c.combo && event.action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP)) {
            chord.key(event.keyCode,event.deviceId,event.action==KeyEvent.ACTION_DOWN,event.repeatCount,SystemClock.uptimeMillis(),c.combo)
            scheduleCheck()
        }
        // Never consume or reinject. Incompatible firmware uses native exit with filtering off.
        return false
    }
    override fun onInterrupt() {org.retros.console.display.ExternalDisplayManager.from(this)?.restorePhone();ReturnSession.clear()}
    override fun onDestroy() {org.retros.console.display.ExternalDisplayManager.from(this)?.detach(this);inputs.unregisterInputDeviceListener(this);ReturnSession.clear();ReturnSession.resetKeys=null;ReturnSession.connected.value=false;super.onDestroy()}
    override fun onInputDeviceRemoved(deviceId: Int) {chord.reset(deviceId);scheduleCheck()}
    override fun onInputDeviceChanged(deviceId: Int) {chord.reset(deviceId);scheduleCheck()}
    override fun onInputDeviceAdded(deviceId: Int) {chord.reset(deviceId);scheduleCheck()}
    // No event text, view contents, key values or persistent input history.
    override fun dump(fd: java.io.FileDescriptor,writer: java.io.PrintWriter,args: Array<out String>?) {
        val c=ControllerBindings.config.value
        writer.println("RetrOS return: ${ReturnSession.status}; active=${ReturnSession.active()}; enabled=${c.returnEnabled}; holdMs=${c.holdMs}")
        writer.println("Controller button edges=$buttonEdges; last source=0x${lastButtonSource.toString(16)}; returns=$returns")
        writer.println("Key filtering=${filterAllowed()}; RetroArch method=${ControllerBindings.config.value.retroArchReturn}; native exit=${RetroArchInputPolicy.nativeExit(c.retroArchReturn)}")
        org.retros.console.display.ExternalDisplayManager.from(this)?.let {writer.println(it.diagnostic())}
    }
}
