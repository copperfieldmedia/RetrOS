package org.retros.console.display

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.*
import android.view.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.retros.console.MainActivity
import org.retros.console.R
import org.retros.console.RetrosApplication
import org.retros.console.data.Settings
import org.retros.console.data.SettingsRepository
import java.lang.ref.WeakReference

data class ModeTrial(val outputId: Int,val outputKey: String,val mode: String,val until: Long)
data class ExternalDisplayState(
    val outputs: List<DisplayOutput> = emptyList(),val bridgeReady: Boolean=false,val controlsReady: Boolean=false,
    val armed: Boolean=false,val phoneActive: String="on",val message: String="Phone screen on",val trial: ModeTrial?=null,val remainingSeconds: Int=0,
    val failedMode: ModeTrial?=null,val savingMode: Boolean=false,val modeSaveError: String?=null
)

/** Owns display inventory, session recovery and optional phone power; never edits emulator INI files. */
class ExternalDisplayManager(private val context: Context,private val repository: SettingsRepository,
    private val backend: PanelPowerBackend=AdbPanelPowerBackend(),
    private val discoverOutputs: ()->List<DisplayOutput> = {DisplayRouting.outputs(context)}) {
    companion object {
        const val BLACKOUT_CLASS="org.retros.console.display.PhoneBlackoutView"
        fun from(context: Context)=(context.applicationContext as? RetrosApplication)?.externalDisplays
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val displays=context.getSystemService(DisplayManager::class.java)
    private val notification=context.getSystemService(NotificationManager::class.java)
    private val mutable=MutableStateFlow(ExternalDisplayState())
    val state: StateFlow<ExternalDisplayState> = mutable.asStateFlow()
    private var settings=Settings()
    private val observedSettings=MutableStateFlow(settings)
    private var activity=WeakReference<Activity>(null)
    private var resumed=false
    private var service: AccessibilityService?=null
    private var overlay: PhoneBlackoutView?=null
    private var overlayManager: WindowManager?=null
    private val session=DisplaySessionPolicy()
    private val native=NativeDisplayLease()
    private val nativeControllerHome=NativeControllerHomeEvidence()
    private val ownHome=OwnHomeFocusEvidence()
    private val nativeControllerCommit=NativeControllerFocusCommit()
    private var nativeFocusAuthorizations=0
    private var nativeFocusCommits=0
    private val phoneChoiceMutex=Mutex()
    private var trial: ModeTrial?=null
    private var failedMode: ModeTrial?=null
    private var savingMode: ModeTrial?=null
    private var modeSaveError: String?=null
    private var requestedOff: Int?=null
    private var lastNotification=false
    private var restoredMessage="Phone screen on"
    private var seenOffFailures=0L
    private var lastForeignWindow="none"
    private val power=PanelPowerCoordinator(scope,{target ->withContext(Dispatchers.IO){backend.exchange(target)}})
    private val listener=object: DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int)=refresh()
        override fun onDisplayChanged(id: Int)=refresh()
        override fun onDisplayRemoved(id: Int) {
            restorePhone("External screen disconnected. Phone restored.")
            if(session.runtimeDisplay==id)session.clearRuntime()
            trial=null;failedMode=null;refresh()
        }
    }
    private val screenReceiver=object: BroadcastReceiver(){override fun onReceive(c: Context?,i: Intent?){nativeControllerHome.cancel(SystemClock.uptimeMillis());restorePhone("Phone restored after screen lock.")}}
    init {
        notification.createNotificationChannel(NotificationChannel("external_display","External display",NotificationManager.IMPORTANCE_LOW))
        displays.registerDisplayListener(listener,Handler(Looper.getMainLooper()))
        androidx.core.content.ContextCompat.registerReceiver(context,screenReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
        scope.launch {repository.settings.collect {settings=it;observedSettings.value=it;evaluate()}}
        scope.launch {
            repository.settings.map { it.values["display_output"] ?: "auto" }.distinctUntilChanged().collect { output ->
                withContext(Dispatchers.IO) { runCatching { ConsoleDock.remember(context, output) } }
            }
        }
        scope.launch {power.state.collect {ack ->
            mutable.value=mutable.value.copy(bridgeReady=ack.available)
            if(ack.failedOffRequests>seenOffFailures) {
                seenOffFailures=ack.failedOffRequests
                restorePhone("Screen-off request failed. Phone screen restored.")
            }else syncPhoneState()
        }}
        scope.launch {
            while(isActive) {
                evaluate()
                delay(750)
            }
        }
    }
    private fun refresh() {mutable.value=mutable.value.copy(outputs=discoverOutputs());evaluate()}
    fun foreground(a: Activity) {activity=WeakReference(a);resumed=true;if(native.token==null)session.clearRuntime();evaluate()}
    fun background(a: Activity) {if(activity.get()===a)resumed=false;evaluate()}
    fun attach(s: AccessibilityService) {service=s;mutable.value=mutable.value.copy(controlsReady=true);evaluate()}
    fun detach(s: AccessibilityService) {if(service===s){nativeControllerHome.cancel(SystemClock.uptimeMillis());restorePhone("Display controls disconnected. Phone restored.");service=null;mutable.value=mutable.value.copy(controlsReady=false)}}
    fun launched(a: Activity,pkg: String?,options: Map<String,String>) {
        val resolved=runtimeDisplayOptions(options,pkg.orEmpty())
        val target=if(resolved["games_follow_display"]=="false") -1 else preferredDisplay(resolved["display_output"] ?: "auto",a.window.decorView.display?.displayId ?: 0,mutable.value.outputs)
        session.launch(pkg,target,SystemClock.elapsedRealtime())
        evaluate()
    }
    fun launchFailed(){session.clearRuntime();restorePhone("Launch failed. Phone restored.")}
    fun nativeBegin(token: String,generation: Long){if(native.prepare(token,SystemClock.elapsedRealtime(),generation)){session.clearRuntime();evaluate()}}
    fun nativeOwns(token: String)=native.token==token
    internal fun hasNativeSession()=native.token!=null && !native.expired(SystemClock.elapsedRealtime())
    /** A HOME entry must reveal the already-paused game, not cover it with another frontend. */
    internal fun returnNativeFromHome(): Boolean {
        if(Build.VERSION.SDK_INT<29 || !hasNativeSession() ||
            !context.getSystemService(PowerManager::class.java).isInteractive || context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)return false
        val component=ComponentName(context,org.retros.console.emulation.runtime.NativeGameActivity::class.java)
        val task=context.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
            it.taskInfo.topActivity==component
        } ?: return false
        return ConsoleDock.focusTask(context,task,component)
    }
    internal fun nativeReattachmentTarget(token: String,taskId: Int,requestedAt: Long): Int {
        if(SystemClock.uptimeMillis()-requestedAt !in 0..1500 || native.token!=token ||
            native.expired(SystemClock.elapsedRealtime()) || !native.visible || native.display!=Display.DEFAULT_DISPLAY ||
            !context.getSystemService(PowerManager::class.java).isInteractive || context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)return 0
        val component=ComponentName(context,org.retros.console.emulation.runtime.NativeGameActivity::class.java)
        val ownsTask=runCatching {context.getSystemService(ActivityManager::class.java).appTasks.any {
            @Suppress("DEPRECATION") val id=if(Build.VERSION.SDK_INT>=29)it.taskInfo.taskId else it.taskInfo.id
            id==taskId && it.taskInfo.topActivity==component
        }}.getOrDefault(false)
        if(!ownsTask)return 0
        val resolved=runtimeDisplayOptions(settings.values,context.packageName)
        if(resolved["games_follow_display"]=="false")return 0
        return preferredDisplay(resolved["display_output"] ?: "auto",Display.DEFAULT_DISPLAY,discoverOutputs())
    }
    internal fun nativeControllerRecoveryEnabled()=Build.VERSION.SDK_INT>=33 && settings.values["controller_external_focus"]!="false" && settings.values["display_output"]!="phone"
    internal fun ownHomeFocus(focused: Boolean,focusedAt: Long,observedAt: Long,sequence: Long,newOwner: Boolean): Boolean {
        val now=SystemClock.uptimeMillis()
        val previouslyFocused=ownHome.focused(now)
        if(!ownHome.observe(focused,focusedAt,observedAt,sequence,now,newOwner))return false
        // Creation/resume reports precede HOME's first focus callback. They are not
        // evidence of a deliberate leave and must not cancel the disconnect episode.
        if(!focused && previouslyFocused)nativeControllerHome.cancel(now)
        else if(focused && now-focusedAt in 0..500)nativeControllerHome.event(true,focusedAt,now)
        return true
    }
    internal fun ownHomeLost(){ownHome.clear();nativeControllerHome.cancel(SystemClock.uptimeMillis())}
    private fun nativeControllerTask(token: String,taskId: Int,display: Int): ActivityManager.AppTask? {
        if(Build.VERSION.SDK_INT<33 || !nativeControllerRecoveryEnabled() || (service==null && !ownHome.focused(SystemClock.uptimeMillis())) ||
            native.token!=token || native.expired(SystemClock.elapsedRealtime()) || native.display!=display || native.visible ||
            state.value.outputs.none {it.id==display} ||
            !context.getSystemService(PowerManager::class.java).isInteractive || context.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            InputDevice.getDeviceIds().none {id->InputDevice.getDevice(id)?.let {org.retros.console.input.PhysicalControllers.isGamepad(it.sources,it.isVirtual)}==true})return null
        val component=ComponentName(context,org.retros.console.emulation.runtime.NativeGameActivity::class.java)
        return runCatching {context.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
            it.taskInfo.taskId==taskId && it.taskInfo.topActivity==component
        }}.getOrNull()
    }
    internal fun nativeControllerFocusAllowed(token: String,taskId: Int,request: NativeControllerFocusPolicy.Request,requestedAt: Long): Long {
        val now=SystemClock.uptimeMillis()
        if(now-requestedAt !in 0..500 || nativeControllerTask(token,taskId,request.display)==null || !nativeControllerHome.authorize(request,now))return 0
        nativeFocusAuthorizations++
        android.util.Log.i("RetrOSDisplay","Native controller focus authorized; ownHome=${ownHome.focused(now)}")
        return nativeControllerCommit.grant(token,taskId,request.display,now,nativeControllerHome.revision)
    }
    internal fun nativeCommitControllerFocus(token: String,authorization: Long,committedAt: Long) {
        val now=SystemClock.uptimeMillis()
        val permit=nativeControllerCommit.consume(authorization,token,now,nativeControllerHome.revision) ?: return
        if(now-committedAt !in 0..500)return
        val task=nativeControllerTask(token,permit.task,permit.display) ?: return
        // Window evidence and final task guards share this Main-thread turn with the move.
        // No new activity/session and no gameplay resume; Android may still decline focus.
        nativeFocusCommits++
        android.util.Log.i("RetrOSDisplay","Returning paused native task ${permit.task} to display ${permit.display}")
        ConsoleDock.focusTask(context,task,ComponentName(context,org.retros.console.emulation.runtime.NativeGameActivity::class.java))
    }
    fun nativeObserve(token: String,generation: Long,display: Int,visible: Boolean,observedAt: Long,sequence: Long): Boolean {
        val now=SystemClock.elapsedRealtime()
        expireNative(now)
        val wasVisible=native.visible
        when(native.observe(token,generation,display,visible,now,observedAt,sequence)) {
            NativeDisplayObservation.REJECTED -> return false
            NativeDisplayObservation.ADOPTED -> session.clearRuntime()
            NativeDisplayObservation.RECOVERED -> {session.clearRuntime();restorePhone("Native game observed. Phone screen remains on.")}
            NativeDisplayObservation.UPDATED -> Unit
        }
        if((visible && display<=0) || (wasVisible && !visible))restorePhone("Native game moved away from the external display. Phone restored.")
        evaluate();return true
    }
    fun nativeEnd(token: String,failed: Boolean=false){if(native.end(token)){if(failed)restorePhone("Native game stopped unexpectedly. Phone restored.");evaluate()}}
    private fun expireNative(now: Long){if(native.expire(now))restorePhone("Native game observation timed out. Phone restored.")}
    fun frontendReturnTarget(): Int {
        val outputs=discoverOutputs()
        val observed=if(native.token!=null)native.currentDisplay() else session.currentRuntimeDisplay()
        return preferredDisplay(settings.values["display_output"] ?: "auto",observed,outputs)
    }
    fun foregroundWindow(pkg: String?,className: String?,fullScreen: Boolean=false,systemPackage: Boolean=false,displayId: Int?=null,contentChanges: Int=0,eventTime: Long=0) {
        (activity.get() as? MainActivity)?.controllerFocus?.event(pkg,className,displayId,fullScreen,contentChanges,eventTime)
        if(pkg!=context.packageName || className!=org.retros.console.emulation.runtime.NativeGameActivity::class.java.name || displayId==null || displayId<=0) {
            val home=resolvedSystemHome(context)
            nativeControllerHome.event(home!=null && pkg==home.packageName && className==home.className && displayId==0 && fullScreen && contentChanges==0,eventTime,SystemClock.uptimeMillis())
        }
        val wasArmed=session.armed
        when(session.window(pkg,context.packageName,className,fullScreen,systemPackage,activeBlackout(),SystemClock.elapsedRealtime(),displayId)) {
            DisplayWindowResult.EXPIRED -> restorePhone("Game launch was not observed. Phone restored.")
            DisplayWindowResult.OTHER_APP -> {
                if(wasArmed)lastForeignWindow="$pkg/$className; display=$displayId; fullScreen=$fullScreen; system=$systemPackage"
                restorePhone("Phone restored while another app is active.")
            }
            DisplayWindowResult.RUNTIME,DisplayWindowResult.FRONTEND -> evaluate()
            DisplayWindowResult.IGNORED -> Unit
        }
    }
    fun activeBlackout()=overlay!=null
    fun diagnostic(): String {
        val snapshot=state.value
        return "Display manager: phone=${snapshot.phoneActive}; armed=${snapshot.armed}; bridgeReady=${snapshot.bridgeReady}; " +
            "runtimeObserved=${session.runtimeObserved}; runtimeDisplay=${session.runtimeDisplay}; nativeDisplay=${native.currentDisplay()}; nativeFocusAuthorizations=$nativeFocusAuthorizations; nativeFocusCommits=$nativeFocusCommits; " +
            "desired=${requestedOff?.toString() ?: "on"}; acknowledgement=${power.state.value.phase}; lastRecoveryWindow=$lastForeignWindow\n"+
            ((activity.get() as? MainActivity)?.controllerFocus?.diagnostic() ?: "Controller focus: no frontend")
    }
    fun choosePhoneMode(key: String,choice: String) {
        require(choice in setOf("on","dim","off"));restorePhone()
        val token=session.choiceToken()
        scope.launch {phoneChoiceMutex.withLock {
            if(!session.choiceIsCurrent(token))return@withLock
            repository.option("phone_screen_$key",choice)
            if(session.completeChoice(token,choice!="on"))evaluate()
        }}
    }
    fun activatePhoneMode(){lastForeignWindow="none";session.activate();evaluate()}
    /** Called on main by the private native-session provider. */
    internal fun nativePhoneControls(token: String,action: String): android.os.Bundle {
        require(action in setOf("","on","dim","off","activate"))
        val output=mutable.value.outputs.firstOrNull {it.id==native.currentDisplay() && !it.simulated}
        val live=native.token==token && native.visible && output!=null
        if(action=="on") {
            if(live)choosePhoneMode(output!!.key,"on") else restorePhone()
        }
        else if(action.isNotBlank() && live && mutable.value.controlsReady) {
            if(action=="activate")activatePhoneMode()
            else if(action!="off" || mutable.value.bridgeReady)choosePhoneMode(output!!.key,action)
        }
        val state=mutable.value
        return android.os.Bundle().apply {
            putBoolean("connected",live);putBoolean("controls",state.controlsReady);putBoolean("bridge",state.bridgeReady)
            putBoolean("armed",state.armed);putString("active",state.phoneActive);putString("message",state.message)
            putString("choice",output?.let {settings.values["phone_screen_${it.key}"]} ?: "on")
        }
    }
    fun restorePhone(message: String="Phone screen on") {
        session.restore();requestedOff=null;restoredMessage=message
        power.restore();removeOverlay();syncPhoneState()
    }
    fun recoverToPhone() {
        restorePhone();trial=null;failedMode=null
        scope.launch {
            repository.option("display_output","phone")
            withContext(Dispatchers.IO) { ConsoleDock.remember(context,"phone") }
            context.startActivity(ConsoleDock.frontendIntent(context,0),ConsoleDock.options(0))
        }
    }
    fun previewMode(output: DisplayOutput,mode: String) {
        if(savingMode!=null)return
        require(mode in setOf("system","auto") || selectDisplayMode(mode,output.modes)!=0)
        restorePhone("Phone restored while testing the picture.")
        failedMode=null;modeSaveError=null;trial=ModeTrial(output.id,output.key,mode,SystemClock.elapsedRealtime()+15000);evaluate()
    }
    fun keepMode(): Boolean {
        if(savingMode!=null)return false
        val current=trial ?: return false
        val outputs=discoverOutputs()
        mutable.value=mutable.value.copy(outputs=outputs)
        val a=activity.get()
        if(SystemClock.elapsedRealtime()>=current.until || !resumed || a==null ||
            !displayModeResult(current.mode,outputs.firstOrNull {it.id==current.outputId && it.key==current.outputKey},a.window.decorView.display?.displayId ?: 0).canKeep) {
            evaluate();return false
        }
        // Keep the request active until the settings collector sees the persisted choice.
        savingMode=current;modeSaveError=null;evaluate()
        scope.launch {
            try {
                val key="display_mode_${current.outputKey}"
                repository.option(key,current.mode)
                // Bound only acknowledgement, never cancel a possibly in-flight settings write.
                withTimeout(3000){observedSettings.first {it.values[key]==current.mode}}
                if(trial===current){trial=null;failedMode=null}
            }catch(_: TimeoutCancellationException) {
                if(trial===current)trial=null
                modeSaveError="Saved preference could not be confirmed. Reopen Display to check."
            }catch(cancelled: CancellationException){throw cancelled}
            catch(_: Exception) {
                if(trial===current)trial=null
                modeSaveError="Could not save the display preference. Try again."
            }finally {savingMode=null;evaluate()}
        }
        return true
    }
    fun cancelMode(){if(savingMode!=null)return;trial=null;failedMode=null;modeSaveError=null;evaluate()}
    fun requestedMode(output: DisplayOutput)=trial?.takeIf {it.outputId==output.id && it.outputKey==output.key}?.mode ?: settings.values["display_mode_${output.key}"] ?: "auto"
    private fun evaluate() {
        val now=SystemClock.elapsedRealtime()
        expireNative(now)
        // Poll during a bounded preview: some OEMs omit display-changed callbacks on refusal.
        if(trial!=null)mutable.value=mutable.value.copy(outputs=discoverOutputs())
        trial?.takeIf {now>=it.until && savingMode!==it}?.let {expired ->
            val output=mutable.value.outputs.firstOrNull {it.id==expired.outputId && it.key==expired.outputKey}
            if(!displayModeResult(expired.mode,output,activity.get()?.window?.decorView?.display?.displayId ?: 0).canKeep)failedMode=expired
            trial=null
        }
        if(session.expire(now))restorePhone("Game launch was not observed. Phone restored.")
        val a=activity.get()
        (a as? MainActivity)?.controllerFocus?.configure(settings.values["controller_external_focus"]!="false" && settings.values["display_output"]!="phone",session.runtimePackage!=null || native.token!=null,service!=null)
        // Compose dialogs own a separate focused window while this activity remains resumed.
        // Other-app accessibility events disarm the session independently.
        val current=if(native.token!=null)native.currentDisplay() else if(resumed && a!=null)a.window.decorView.display?.displayId ?: 0
            else session.currentRuntimeDisplay()
        val output=mutable.value.outputs.firstOrNull {it.id==current && !it.simulated}
        if(resumed && a!=null) {
            val actual=mutable.value.outputs.firstOrNull {it.id==a.window.decorView.display?.displayId}
            val mode=actual?.let {selectDisplayMode(requestedMode(it),it.modes)} ?: 0
            if(a.window.attributes.preferredDisplayModeId!=mode)a.window.attributes=a.window.attributes.apply {preferredDisplayModeId=mode}
        }
        val choice=output?.let {settings.values["phone_screen_${it.key}"]} ?: "on"
        val runtimeChoice=session.runtimePackage?.let {settings.values["emulator_phone_$it"]}?.takeIf {it in setOf("on","dim","off")} ?: choice
        val ready=if(native.token!=null)native.visible && native.display>0 else session.readyForBlackout()
        val wanted=if(session.armed && ready && output!=null && service!=null && trial==null)runtimeChoice else "on"
        if(wanted!="on" && ensureOverlay()) {
            requestPanel(if(wanted=="off" && mutable.value.bridgeReady)output!!.id else null)
            if(wanted=="off" && !mutable.value.bridgeReady){restorePhone("Screen-off helper unavailable. Choose Dim phone or enable the ADB helper.")}
        }else {requestPanel(null);removeOverlay()}
        syncPhoneState()
        mutable.value=mutable.value.copy(armed=session.armed,trial=trial,failedMode=failedMode,savingMode=savingMode!=null,modeSaveError=modeSaveError,remainingSeconds=trial?.let {((it.until-now+999)/1000).toInt().coerceAtLeast(0)} ?: 0)
    }
    private fun requestPanel(target: Int?) {
        if(requestedOff==target)return
        requestedOff=target
        if(target==null)power.restore() else power.requestOff(target)
    }
    private fun syncPhoneState() {
        val phase=power.state.value.phase
        val (active,message)=when(phase) {
            PanelPowerPhase.RESTORING -> "restoring" to "Restoring phone panel · waiting for helper acknowledgement"
            PanelPowerPhase.UNCONFIRMED -> "unconfirmed" to "Phone restoration not confirmed. The helper guardian will attempt recovery."
            PanelPowerPhase.REQUESTING_OFF -> "off-pending" to "Phone panel off requested · waiting for helper acknowledgement"
            PanelPowerPhase.OFF -> "off" to "Phone panel off acknowledged · HDMI active"
            PanelPowerPhase.ON -> if(overlay!=null)"dim" to "Phone dimmed · tap it to restore" else "on" to restoredMessage
        }
        // Keep recovery available while ON is awaiting acknowledgement, even after removing blackout.
        showNotification(overlay!=null || phase!=PanelPowerPhase.ON)
        mutable.value=mutable.value.copy(armed=session.armed,phoneActive=active,message=message)
    }
    private fun ensureOverlay(): Boolean {
        if(overlay!=null)return true
        val s=service ?: return false
        return try {
            val display=displays.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
            val dc=s.createDisplayContext(display)
            val wc=if(Build.VERSION.SDK_INT>=30)dc.createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,null) else dc
            val wm=wc.getSystemService(WindowManager::class.java)
            val view=PhoneBlackoutView(wc){restorePhone()}
            val flags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            val p=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,flags,PixelFormat.OPAQUE).apply {
                title="RetrOS phone screen";screenBrightness=0f
                if(Build.VERSION.SDK_INT>=30)layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            wm.addView(view,p);overlay=view;overlayManager=wm;true
        }catch(_: RuntimeException){session.restore();restoredMessage="Phone dimming unavailable on this device.";false}
    }
    private fun removeOverlay(){overlay?.let {runCatching {overlayManager?.removeViewImmediate(it)}};overlay=null;overlayManager=null}
    private fun showNotification(show: Boolean) {
        if(show==lastNotification)return;lastNotification=show
        if(!show){notification.cancel(47);return}
        val restore=PendingIntent.getBroadcast(context,47,Intent(context,DisplayRecoveryReceiver::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(context,48,Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {notification.notify(47,NotificationCompat.Builder(context,"external_display").setSmallIcon(R.drawable.ic_launcher).setContentTitle("RetrOS on external display").setContentText("Restore the phone screen at any time.").setContentIntent(open).addAction(0,"Restore phone screen",restore).setOngoing(true).build())}
    }
}

class PhoneBlackoutView(context: Context,private val restore: ()->Unit): View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(119,119,119);textSize=16*resources.displayMetrics.scaledDensity;textAlign=Paint.Align.CENTER}
    init {setBackgroundColor(Color.BLACK);contentDescription="Restore phone screen";setOnClickListener {restore()};isFocusable=false}
    override fun getAccessibilityClassName(): CharSequence=ExternalDisplayManager.BLACKOUT_CLASS
    override fun onDraw(canvas: Canvas){super.onDraw(canvas);canvas.drawText("Tap to restore phone screen",width/2f,height-64*resources.displayMetrics.density,paint)}
}
class DisplayRecoveryReceiver: BroadcastReceiver(){override fun onReceive(context: Context,intent: Intent){ExternalDisplayManager.from(context)?.restorePhone()}}
