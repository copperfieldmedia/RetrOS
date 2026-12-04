@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.emulation.runtime

import android.content.Intent
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import org.retros.console.frontend.IconAction
import org.retros.console.frontend.ActionStrip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject
import org.retros.console.emulation.catalog.CoreDescriptor
import org.retros.console.theme.ConsoleButton
import org.retros.console.theme.ConsoleDialog
import org.retros.console.theme.Panel
import org.retros.console.frontend.NativeCoreOptionsPanel
import org.retros.console.frontend.frontendInsets
import org.retros.console.frontend.presentationDisplay
import org.retros.console.frontend.rememberFrontendDisplays
import org.retros.console.input.ControllerBindings
import org.retros.console.input.ControllerConfig
import org.retros.console.input.NativeHotkeys
import org.retros.console.input.consoleKeyEvent
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.LocalTokens
import org.retros.console.theme.ThemeSpec
import org.retros.console.emulation.settings.*
import org.retros.console.emulation.catalog.CoreSettingsLayer

private val standaloneRenderers = setOf("dolphin","eden","armsx2")

internal class NativeSessionOwner: androidx.lifecycle.ViewModel() {
    var session: NativeSession?=null
    var menuOpened=false
    val lifetime=android.os.Binder()
    var hostLayers: Map<CoreSettingsLayer,HostSettingsPatch>?=null
    var optionsSession: NativeSession?=null
    val effectiveOptions=mutableStateMapOf<String,String>()
    var backupIdentity=""
    val uiAttachment=NativeUiAttachment()
    val displayReattachment=NativeDisplayReattachment()
    private var endRegistration:(()->Unit)?=null
    private var retired=false
    fun register(context:android.content.Context,token:String) {
        if(endRegistration==null)endRegistration={NativeControlClient.end(context,token)}
    }
    fun releaseRegistration() { val end=endRegistration;endRegistration=null;end?.invoke() }
    fun workerClosed(){if(retired)releaseRegistration()}
    override fun onCleared(){
        retired=true
        val running=session
        if(running==null || running.status.value.closed)releaseRegistration() else running.exit()
    }
}

class NativeGameActivity: ComponentActivity(),InputManager.InputDeviceListener {
    private val owner: NativeSessionOwner by viewModels()
    private lateinit var core: CoreDescriptor
    private lateinit var snapshot: JSONObject
    private lateinit var session: NativeSession
    private var overlay by mutableStateOf(false)
    private var menuPage by mutableStateOf("Game")
    private var tabFocusRequest by mutableIntStateOf(0)
    private val pauseTabs by lazy { buildList {
        add("Game")
        if("serialize" in core.capabilities)add("States")
        add("Settings");add("Core");add("Shaders")
        if(core.capabilities.any {it=="serialize" || it=="save-ram"})add("Backups")
        add("Display")
    } }
    private var stateLoadTicket: Any? by mutableStateOf(null)
    private var incomingState: String?=null
    private var controllerConnected by mutableStateOf(false)
    private var physicalControllerIds=emptySet<Int>()
    private var controllerRecoveryHint by mutableStateOf(false)
    private var menuFocusGeneration by mutableIntStateOf(0)
    private var padKeyObserved=false
    private var padMotionObserved=false
    private var displayRecoveryMessage by mutableStateOf("")
    private val controllerFocus=org.retros.console.display.NativeControllerFocusPolicy()
    private var sessionGeneration by mutableIntStateOf(0)
    private var exitPending by mutableStateOf(false)
    private var closeObserver: kotlinx.coroutines.Job? = null
    private var leavingSession = false
    private var switchPending: Intent? by mutableStateOf(null)
    private val input by lazy {getSystemService(InputManager::class.java)}
    private var host by mutableStateOf(HostSettings())
    private var hostScope by mutableStateOf(CoreSettingsLayer.SESSION)
    private var hostMessage by mutableStateOf("")
    private var shaderMessage by mutableStateOf("")
    private var shaderRetry by mutableIntStateOf(0)
    private val inputRouter=NativeInputRouter(HostSettings.allowedInputKeys)
    private var stylusFocused by mutableStateOf(false)
    private var stylusChord = emptySet<Int>()
    private var stylusChordDown = false
    private var suppressedStylusKeys = emptySet<Int>()
    private var pendingSelect = false
    private val padMappers=mutableMapOf<Int,org.retros.console.input.NativePadMapper>()
    private val menuAxisClicks=org.retros.console.input.NativeMenuAxisClicks()
    private val analogSystem get()=::snapshot.isInitialized && snapshot.optString("system") in setOf("n64","psx","ps1","gc","gamecube","psp","dreamcast","wii","wiiu","nds","n3ds")
    private fun padMapper(device: InputDevice)=padMappers.getOrPut(device.id) {org.retros.console.input.NativePadMapper(org.retros.console.input.NativeControllerProfiles.load(this,device))}
    private fun syncPad(device: InputDevice) {
        val mapper=padMapper(device);val keys=mapper.keys()
        (HostSettings.allowedInputKeys+combo+stylusChord).forEach {inputRouter.gamepadKey(device.id,it,it in keys)}
        val lx=mapper.axis("lx",MotionEvent.AXIS_X);val ly=mapper.axis("ly",MotionEvent.AXIS_Y)
        val rx=mapper.axis("rx",MotionEvent.AXIS_Z);val ry=mapper.axis("ry",MotionEvent.AXIS_RZ)
        if(listOf(lx,ly,rx,ry,mapper.trigger(true),mapper.trigger(false)).any {kotlin.math.abs(it)>host.deadZone})inputRouter.claimGamepad(device.id)
        inputRouter.gamepadMotion(device.id,if(analogSystem && snapshot.optString("system")!="nds" && !overlay)0f else lx,if(analogSystem && snapshot.optString("system")!="nds" && !overlay)0f else ly,mapper.hat(MotionEvent.AXIS_HAT_X),mapper.hat(MotionEvent.AXIS_HAT_Y))
        if(analogSystem && ::session.isInitialized && inputRouter.snapshot().assignedGamepadId==device.id) {
            fun filtered(v: Float)=if(kotlin.math.abs(v)<=host.deadZone)0f else (kotlin.math.abs(v)-host.deadZone)/(1f-host.deadZone)*if(v<0)-1f else 1f
            if (stylusFocused) {
                val left = lx*lx+ly*ly >= rx*rx+ry*ry
                session.analog(0f,0f,filtered(if(left) lx else rx),filtered(if(left) ly else ry))
                session.triggers(0f,0f)
            } else {
                session.analog(filtered(lx),filtered(ly),filtered(rx),filtered(ry))
                session.triggers(mapper.trigger(true),mapper.trigger(false))
            }
        }
    }
    private val dialogs=mutableSetOf<Window>()
    private var combo=setOf(KeyEvent.KEYCODE_BUTTON_START,KeyEvent.KEYCODE_BUTTON_SELECT)
    private var comboLatched=false
    private val axis=org.retros.console.input.AxisNavigator()
    private var currentSurface: Surface?=null
    private var gameSurface:android.view.SurfaceView?=null
    private var captureKeys=emptySet<String>()
    private val captureRecording=kotlinx.coroutines.flow.MutableStateFlow(false)
    private val captureDelegate=lazy {GameCapture(applicationContext,{captureRecording.value=it}){android.widget.Toast.makeText(this,it,android.widget.Toast.LENGTH_SHORT).show()}}
    private val gameCapture by captureDelegate
    private fun capture(kind:String) {
        val view=gameSurface ?: return
        val surface=view.holder.surface.takeIf {it.isValid} ?: return
        val rect=view.holder.surfaceFrame;val title=snapshot.optString("title","RetrOS")
        if(kind=="capture_screenshot")gameCapture.screenshot(surface,rect.width(),rect.height(),title)
        else{session.captureAudio=gameCapture::audio;gameCapture.toggle(surface,rect.width(),rect.height(),title,session.captureRate)}
    }
    private var resumed=false
    private var theme=ThemeSpec()
    private var scale=1f
    private var failure: String? by mutableStateOf(null)
    private var displayMode: NativeWindowDisplayMode?=null
    private val audioFocus by lazy {NativeAudioFocus(this){showMenu()}}
    private fun resumeGame(){if(stateLoadTicket!=null)return;cancelControllerRecovery();cancelDisplayReattachment();controllerFocus.focus(window.decorView.hasWindowFocus(),window.decorView.display?.displayId ?: -1,android.os.SystemClock.uptimeMillis());if(audioFocus.acquire()){releaseInput();overlay=false;owner.menuOpened=false;session.foreground(resumed && window.decorView.hasWindowFocus());session.resume()}else showMenu()}
    private fun loadAndPlay(request: String) {
        if(stateLoadTicket!=null || !overlay || !controllerRecoverySafe() || !hasWindowFocus())return
        val loading=session
        val ticket=Any()
        stateLoadTicket=ticket
        loading.load(request) {loaded ->
            if(stateLoadTicket!==ticket)return@load
            stateLoadTicket=null
            if(loaded && session===loading && overlay && controllerRecoverySafe() && hasWindowFocus())resumeGame()
        }
    }
    private fun stepPauseTab(direction: Int,focusTab: Boolean) {
        if(!overlay || dialogs.isNotEmpty() || exitPending || switchPending!=null || !::session.isInitialized)return
        val state=session.status.value
        if(!state.ready || state.closed || state.error!=null)return
        val current=pauseTabs.indexOf(if(menuPage=="Game patches")"Core" else menuPage).coerceAtLeast(0)
        menuPage=pauseTabs[Math.floorMod(current+direction,pauseTabs.size)]
        if(focusTab)tabFocusRequest++
    }
    private val controllerTabStep: (Int)->Unit={stepPauseTab(it,true)}
    private val reports=android.os.Handler(android.os.Looper.getMainLooper())
    private var nativeToken=""
    private var uiToken=0L
    private var destroyed=false
    private var focusLostAt=Long.MIN_VALUE
    private var controllerRecoveryGeneration=0L
    private var displayReattachmentTarget: Int?=null
    private fun controllerRecoverySafe()=resumed && !destroyed && !isFinishing && owner.uiAttachment.owns(uiToken) &&
        failure==null && !exitPending && switchPending==null && dialogs.isEmpty() && currentSurface?.isValid==true &&
        ::session.isInitialized && session.status.value.let {it.ready && !it.closed && it.error==null}
    private val recoverControllerFocus=Runnable {
        val request=controllerFocus.attempt(window.decorView.display?.displayId ?: -1,android.os.SystemClock.uptimeMillis(),
            controllerRecoverySafe() && controllerConnected && overlay && !window.decorView.hasWindowFocus()) ?: return@Runnable
        android.util.Log.i("RetrOSDisplay","Native controller reconnect requests focus on display ${request.display}")
        reportDisplay()
        val generation=controllerRecoveryGeneration
        NativeControlClient.recoverFocus(applicationContext,nativeToken,taskId,request,owner.lifetime){authorization,setupNeeded->
            if(generation!=controllerRecoveryGeneration || !controllerRecoverySafe() || !controllerConnected || !overlay ||
                window.decorView.hasWindowFocus() || window.decorView.display?.displayId!=request.display)return@recoverFocus
            controllerRecoveryHint=setupNeeded
            // Main rechecks its latest foreground evidence and exact task immediately before moving.
            if(authorization>0)NativeControlClient.commitFocus(applicationContext,nativeToken,authorization,owner.lifetime)
        }
    }
    private fun scheduleControllerRecovery(){reports.removeCallbacks(recoverControllerFocus);reports.postDelayed(recoverControllerFocus,650)}
    private fun cancelControllerRecovery(){controllerRecoveryGeneration++;controllerFocus.cancel();reports.removeCallbacks(recoverControllerFocus)}
    private fun cancelDisplayReattachment(){if(owner.uiAttachment.owns(uiToken))owner.displayReattachment.cancel()}
    private fun displayReattachmentSafe()=controllerRecoverySafe() && window.decorView.hasWindowFocus() &&
        window.decorView.display?.displayId==Display.DEFAULT_DISPLAY &&
        getSystemService(android.os.PowerManager::class.java).isInteractive &&
        !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
    private fun reattachDisplay() {
        val outputs=runCatching {org.retros.console.display.DisplayRouting.outputs(this)}.getOrDefault(emptyList())
        owner.displayReattachment.observe(outputs.map {it.id}.toSet())
        val actual=window.decorView.display?.displayId ?: -1
        if(actual==displayReattachmentTarget){displayReattachmentTarget=null;displayRecoveryMessage=""}
        val request=owner.displayReattachment.begin(actual,displayReattachmentSafe(),android.os.SystemClock.uptimeMillis()) ?: return
        android.util.Log.i("RetrOSDisplay","Native relocation requested from $actual to available outputs ${outputs.map {it.id}}")
        val existingSession=session
        NativeControlClient.reattachDisplay(applicationContext,nativeToken,taskId,owner.lifetime) onTarget@{target->
            android.util.Log.i("RetrOSDisplay","Native relocation target $target; focused=${window.decorView.hasWindowFocus()}; display=${window.decorView.display?.displayId}")
            if(destroyed || !owner.uiAttachment.owns(uiToken))return@onTarget
            val available=runCatching {org.retros.console.display.DisplayRouting.outputs(this)}.getOrDefault(emptyList())
            owner.displayReattachment.observe(available.map {it.id}.toSet())
            if(!owner.displayReattachment.consume(request,target,window.decorView.display?.displayId ?: -1,
                    displayReattachmentSafe() && session===existingSession,
                    android.os.SystemClock.uptimeMillis()))return@onTarget
            // Queue pause before any surface/lifecycle changes. Never resume after relocation.
            // A denied phone/system preference has no effect on gameplay.
            showMenu()
            val intent=NativeDisplayRelocation.intent(this,nativeToken)
            try {
                val manager=getSystemService(android.app.ActivityManager::class.java)
                if(android.os.Build.VERSION.SDK_INT>=29 && !manager.isActivityStartAllowedOnDisplay(this,target,intent))return@onTarget
                val task=manager.appTasks.firstOrNull {
                    @Suppress("DEPRECATION") val id=if(android.os.Build.VERSION.SDK_INT>=29)it.taskInfo.taskId else it.taskInfo.id
                    id==taskId && it.taskInfo.topActivity==componentName
                } ?: return@onTarget
                // No asynchronous work between these final local checks and the exact own-task move.
                if(!displayReattachmentSafe() || session!==existingSession || !overlay || !owner.menuOpened)return@onTarget
                displayReattachmentTarget=target
                // AppTask.startActivity constrains launch to that task's existing display.
                // NEW_TASK allows Android to reparent our existing task to the requested output.
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),android.app.ActivityOptions.makeBasic().setLaunchDisplayId(target).toBundle())
                // Unplugging can uncover the system launcher beneath the game. Once
                // Android accepts the move, put the settings panel back on the phone
                // before returning controller focus to this same game task.
                runCatching { org.retros.console.startup.ConsoleLauncher.prepareExternalHome(this, reveal = true) }
                    .onFailure { android.util.Log.w("RetrOSDisplay", "Could not restore the phone settings panel", it) }
                org.retros.console.display.ConsoleDock.focusTask(this,task,componentName)
                reports.postDelayed({
                    if(!destroyed && owner.uiAttachment.owns(uiToken) && displayReattachmentTarget==target &&
                        window.decorView.display?.displayId!=target)displayRecoveryMessage="The game is paused on the phone. Reconnect the external screen to try moving it again."
                },2000)
            }catch(_: RuntimeException){displayReattachmentTarget=null;displayRecoveryMessage="Could not move the paused game to the external screen. Reconnect the screen to retry."}
        }
    }
    private val reportLoop=object: Runnable {override fun run(){reportDisplay();reports.postDelayed(this,750)}}
    private fun ownsFocusedWindow()=window.decorView.hasWindowFocus() || dialogs.any {it.decorView.isAttachedToWindow && it.decorView.hasWindowFocus() && it.decorView.display?.displayId==window.decorView.display?.displayId}
    fun controllerDialog(dialog: Window,present: Boolean){cancelControllerRecovery();cancelDisplayReattachment();if(present)dialogs.add(dialog) else dialogs.remove(dialog);reports.post {reportDisplay()}}
    private fun reportDisplay(){
        if(destroyed || !owner.uiAttachment.owns(uiToken))return
        // Android has no public Activity display-migration callback. The existing heartbeat
        // also covers moves between displays whose configurations happen to be identical.
        displayMode?.refresh()
        // Do not publish a transient loss between our Activity and its owned dialog.
        // No new visible observation is invented; foreign windows still fail closed.
        if(resumed && !ownsFocusedWindow() && android.os.SystemClock.elapsedRealtime()-focusLostAt in 0..249)return
        if(nativeToken.isNotEmpty())NativeControlClient.report(applicationContext,nativeToken,window.decorView.display?.displayId ?: -1,resumed && ownsFocusedWindow() && currentSurface?.isValid==true,owner.lifetime)
        if(::session.isInitialized) {
            reattachDisplay()
            incomingState?.let {request->
                if(overlay && controllerRecoverySafe() && hasWindowFocus()) {
                    incomingState=null
                    loadAndPlay(request)
                }
            }
        }
    }
    private fun configureHost(){host=HostSettingsLayers.resolve(owner.hostLayers.orEmpty()).settings;inputRouter.configure(HostSettings.allowedInputKeys+combo+stylusChord,host.deadZone);releaseInput();if(::session.isInitialized)session.configure(host)}
    private fun changeHost(value: HostSettings?){
        val layers=owner.hostLayers.orEmpty().toMutableMap();val delta=if(value!=null)HostSettingsLayers.diff(host,value) else HostSettingsPatch()
        if(value==null)layers.remove(hostScope) else layers[hostScope]=HostSettingsLayers.merge(layers[hostScope] ?: HostSettingsPatch(),delta)
        owner.hostLayers=layers;configureHost()
        if(hostScope!=CoreSettingsLayer.SESSION)NativeControlClient.profile(applicationContext,nativeToken,hostScope,delta,value==null){ok->hostMessage=if(ok)"Profile saved." else "Could not save the profile. Changes currently apply only to this session."}
        else hostMessage="Session settings applied."
    }

    private fun applyShader(value: org.retros.console.emulation.shaders.ShaderSelection) {
        val destination=hostScope
        val patch=HostSettingsPatch(mapOf("videoShader" to value.encode()))
        val layers=owner.hostLayers.orEmpty().toMutableMap()
        for(layer in setOf(destination,CoreSettingsLayer.SESSION)) {
            layers[layer]=HostSettingsLayers.merge(layers[layer] ?: HostSettingsPatch(),patch)
        }
        owner.hostLayers=layers
        configureHost()
        if(destination==CoreSettingsLayer.SESSION) hostMessage="Session preset applied."
        else NativeControlClient.profile(applicationContext,nativeToken,destination,patch,false) {ok->
            hostMessage=if(ok)"Current preset saved for this ${destination.name.lowercase(java.util.Locale.ROOT)}." else "Preset applied for this session. Could not save it for the next launch."
        }
    }

    private fun inheritShader() {
        val layers=owner.hostLayers.orEmpty().toMutableMap()
        // Removing a saved preset also clears its live preview, revealing the inherited picture immediately.
        for(layer in setOf(hostScope,CoreSettingsLayer.SESSION)) layers[layer]?.let {layers[layer]=HostSettingsLayers.resetField(it,"videoShader")}
        owner.hostLayers=layers
        configureHost()
        if(hostScope!=CoreSettingsLayer.SESSION) NativeControlClient.profile(applicationContext,nativeToken,hostScope,HostSettingsPatch(),false,true) {ok->
            hostMessage=if(ok)"Inherited preset restored." else "Could not save the inherited preset."
        } else hostMessage="Inherited preset restored."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        menuPage=savedInstanceState?.getString("pausePage") ?: "Game"
        // A reparent request is meaningful only to an already-live Activity. If Android creates
        // another one, finish without touching the existing token, owner, saves or core worker.
        if(NativeDisplayRelocation.isRequest(intent)){finish();return}
        uiToken=owner.uiAttachment.attach()
        if(android.os.Build.VERSION.SDK_INT>=30)window.attributes=window.attributes.apply {layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS}
        else if(android.os.Build.VERSION.SDK_INT>=28)window.attributes=window.attributes.apply {layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES}
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowInsetsControllerCompat(window,window.decorView).apply {hide(WindowInsetsCompat.Type.systemBars());systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE}
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            val json=intent.getStringExtra("native_session") ?: error("Missing game session.")
            require(json.length<=131072)
            snapshot=JSONObject(json);require(snapshot.getInt("schema")==1)
            nativeToken=snapshot.getString("token");require(Regex("[a-f0-9-]{36}").matches(nativeToken))
            core=NativeRuntime.manifest(this).cores.first {it.id==snapshot.getString("core") && it.version==snapshot.getString("version") && it.commit==snapshot.getString("commit")}
            require(snapshot.getString("game").length in 1..512 && snapshot.getString("uri").length<=16384)
            val restored=savedInstanceState!=null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY!=0
            if(restored && owner.session==null && !NativeControlClient.ownsLaunch(this,nativeToken,core.id,snapshot.getString("game"))) {
                if(isTaskRoot)finishAndRemoveTask() else finish()
                return
            }
            owner.register(applicationContext,nativeToken)
            theme=ThemeSpec.parse(snapshot.getString("theme"));scale=snapshot.optDouble("scale",1.0).toFloat().also {require(it.isFinite() && it in org.retros.console.display.interfaceScaleRange)}
            displayMode=NativeWindowDisplayMode(this,NativeDisplayPreferences.parse(snapshot.optJSONObject("display")))
            combo=snapshot.getJSONArray("combo").let {a->require(a.length() in 2..3);(0 until a.length()).map {a.getInt(it).also {code->require(code in ControllerBindings.buttons)}}.toSet()}
            stylusChord = if (core.id == "azahar") NativeHotkeys.buttons(
                snapshot.optString(NativeHotkeys.STYLUS, NativeHotkeys.defaults.getValue(NativeHotkeys.STYLUS))) else emptySet()
            ControllerBindings.config.value=ControllerConfig(confirm=snapshot.getInt("confirm"),back=snapshot.getInt("back"),menu=snapshot.getInt("menu"),
                previous=snapshot.optInt("previous",KeyEvent.KEYCODE_BUTTON_L1),next=snapshot.optInt("next",KeyEvent.KEYCODE_BUTTON_R1),combo=combo)
            if(owner.hostLayers==null)owner.hostLayers=snapshot.getJSONObject("hostLayers").let {j->require(j.length()<=CoreSettingsLayer.entries.size);j.keys().asSequence().associate {name->CoreSettingsLayer.valueOf(name) to HostSettingsLayers.parsePatch(j.getString(name))}}
            configureHost()
            startSession(reuse=true)
        }catch(_: Exception){failure="The session settings are unavailable or incompatible. Return to the library and select a supported core."}
        if(android.os.Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false)
        setContent {Content()}
        reports.post(reportLoop)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pausePage",menuPage)
        super.onSaveInstanceState(outState)
    }
    private fun startSession(reuse: Boolean=false) {
        if(!reuse && owner.session?.status?.value?.closed==false)return
        val options=snapshot.getJSONObject("options").let {j->require(j.length()<=256);j.keys().asSequence().associateWith {j.getString(it)}}
        options.forEach { (key,value)->core.coreOptions.validate(key,value) }
        if(!reuse){menuPage="Game";stateLoadTicket=null;incomingState=null}
        session=if(reuse && owner.session!=null)owner.session!! else NativeSession(applicationContext,core,snapshot.getString("game"),android.net.Uri.parse(snapshot.getString("uri")),snapshot.getString("extension"),options,onClosed=owner::workerClosed,initialHost=host,collectDiagnostics=snapshot.optBoolean("diagnostics",false),initialState=snapshot.optString("resume").takeIf {it.isNotEmpty()},contentRoot=snapshot.optString("contentRoot"),contentRelativePath=snapshot.optString("contentRelativePath"),raConsole=snapshot.optInt("raConsole"),raHash=snapshot.optString("raHash"))
        if(owner.session!==session)owner.backupIdentity=java.util.UUID.randomUUID().toString()
        owner.session=session
        sessionGeneration++;session.foreground(resumed && window.decorView.hasWindowFocus());overlay=if(reuse)owner.menuOpened else false;owner.menuOpened=overlay;exitPending=false
        watchForExit()
    }
    private fun watchForExit() {
        closeObserver?.cancel()
        val watched=session
        // A closed core must release its task even when HDMI or a file picker has stopped this UI.
        closeObserver=lifecycleScope.launch {
            val last=watched.status.first {it.closed}
            if(session===watched && owner.uiAttachment.owns(uiToken) && (last.error==null || exitPending))finishSession()
        }
    }
    private fun finishSession() {
        if(leavingSession || isFinishing || destroyed)return
        leavingSession=true
        cancelControllerRecovery()
        cancelDisplayReattachment()
        owner.releaseRegistration()
        val next=switchPending
        switchPending=null
        if (next == null && exitPending) runCatching {
            val dock = org.retros.console.display.ConsoleDock
            dock.open(this, dock.target(this))
        }.onFailure { android.util.Log.w("RetrOSDisplay", "Could not return to the selected console display", it) }
        if (isTaskRoot) finishAndRemoveTask() else finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0,0)
        if(next!=null)startActivity(next)
    }
    private fun exitGame() = closeGame(false)
    private fun saveAndExitGame() = closeGame(true)
    private fun closeGame(saveState: Boolean) {
        if(exitPending || leavingSession)return
        stateLoadTicket=null;incomingState=null
        cancelControllerRecovery()
        cancelDisplayReattachment()
        releaseInput()
        if(!::session.isInitialized || session.status.value.closed){finishSession();return}
        exitPending=true
        val closing=session
        fun watchShutdown() {
            reports.postDelayed({
                if(!destroyed && !isFinishing && exitPending && session===closing && !closing.status.value.closed)
                    failure="The core is taking longer than expected to close. You can return to the library to recover."
            },10_000)
        }
        if(saveState && closing.status.value.ready && closing.status.value.error==null)
            closing.saveAndExit(onStopping=::watchShutdown,onFailed={exitPending=false})
        else {closing.exit();watchShutdown()}
    }
    private fun showMenu() {if(::session.isInitialized){stateLoadTicket=null;incomingState=null;releaseInput();session.pause();if(!overlay)menuFocusGeneration++;overlay=true;owner.menuOpened=true}}
    private fun setStylusFocus(active: Boolean) {
        if (active == stylusFocused) return
        stylusFocused = active
        session.threeDsStylusFocus(active, owner.effectiveOptions.toMap())
    }
    private fun releaseInput(){setStylusFocus(false);stylusChordDown=false;pendingSelect=false;suppressedStylusKeys=emptySet();org.retros.console.input.ControllerPageScroll.releaseStick();menuAxisClicks.reset();padMappers.values.forEach {it.clear()};inputRouter.releaseAll();comboLatched=false;captureKeys=emptySet();axis.reset();if(::session.isInitialized){session.input(0);session.analog(0f,0f,0f,0f);session.triggers(0f,0f)}}
    override fun onResume(){super.onResume();resumed=true;displayMode?.resume();input.registerInputDeviceListener(this,null);refreshControllers(trackReconnect=false);if(::session.isInitialized)session.foreground(window.decorView.hasWindowFocus());reportDisplay()}
    override fun onPause(){cancelControllerRecovery();cancelDisplayReattachment();resumed=false;displayMode?.pause();releaseInput();if(::session.isInitialized){session.foreground(false);showMenu()};audioFocus.release();input.unregisterInputDeviceListener(this);reportDisplay();super.onPause()}
    override fun onDestroy(){if(captureDelegate.isInitialized()){if(::session.isInitialized)session.captureAudio=null;gameCapture.close()};cancelControllerRecovery();cancelDisplayReattachment();destroyed=true;displayMode?.pause();reports.removeCallbacksAndMessages(null);audioFocus.close();super.onDestroy()}
    override fun onUserLeaveHint(){cancelControllerRecovery();cancelDisplayReattachment();super.onUserLeaveHint()}
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration){super.onConfigurationChanged(newConfig);displayMode?.refresh()}
    override fun onWindowFocusChanged(hasFocus: Boolean){super.onWindowFocusChanged(hasFocus);if(!hasFocus)org.retros.console.input.ControllerPageScroll.reset();controllerFocus.focus(hasFocus,window.decorView.display?.displayId ?: -1,android.os.SystemClock.uptimeMillis());if(hasFocus){controllerRecoveryGeneration++;reports.removeCallbacks(recoverControllerFocus);displayMode?.refresh()}else {cancelDisplayReattachment();focusLostAt=android.os.SystemClock.elapsedRealtime();scheduleControllerRecovery()};if(::session.isInitialized){if(!hasFocus && resumed)showMenu();session.foreground(resumed && hasFocus);if(hasFocus && !overlay && !audioFocus.acquire())showMenu()};reports.postDelayed({reportDisplay()},if(hasFocus)0 else 250)}
    private fun discardRequest(request: Intent?){request?.getStringExtra("native_session")?.let {runCatching {JSONObject(it).getString("token")}.getOrNull()}?.takeIf {it!=nativeToken}?.let {NativeControlClient.end(applicationContext,it)}}
    override fun onNewIntent(intent: Intent){
        cancelControllerRecovery()
        cancelDisplayReattachment()
        super.onNewIntent(intent)
        if(NativeDisplayRelocation.isRequest(intent)) {
            if(NativeDisplayRelocation.matches(intent,nativeToken) && owner.uiAttachment.owns(uiToken) && !exitPending && switchPending==null)showMenu()
            // Retain the original game launch Intent for any later Activity recreation.
            return
        }
        if(exitPending && !leavingSession){discardRequest(switchPending);switchPending=intent;return}
        val next=runCatching {JSONObject(intent.getStringExtra("native_session")!!)}.getOrNull()
        if(next!=null && listOf("game","core","version","commit").all {next.optString(it)==snapshot.getString(it)}) {
            discardRequest(intent);showMenu()
            incomingState=next.optString("resume").takeIf {it.isNotBlank()}
            reportDisplay()
            return
        }
        discardRequest(switchPending);switchPending=intent;showMenu()
    }
    private fun refreshControllers(trackReconnect: Boolean=true){
        val physical=org.retros.console.input.PhysicalControllers.snapshot(InputDevice.getDeviceIds().asIterable().mapNotNull {id->InputDevice.getDevice(id)?.let {org.retros.console.input.PhysicalControllers.Device(id,it.name,it.sources,it.isVirtual)}})
        val reconnected=physicalControllerIds.isEmpty() && physical.isNotEmpty()
        if(trackReconnect && physicalControllerIds.isNotEmpty() && physical.isEmpty()) {
            controllerRecoveryGeneration++;reports.removeCallbacks(recoverControllerFocus)
            controllerFocus.disconnected(window.decorView.display?.displayId ?: -1,android.os.SystemClock.uptimeMillis(),controllerRecoverySafe())
        }
        physicalControllerIds=physical.keys.toSet();controllerConnected=physical.isNotEmpty();inputRouter.updateGamepads(physical.keys)
        if(controllerConnected)repeat(16){inputRouter.touchButton(it,false)}
        updateInput()
        if(trackReconnect && reconnected){padKeyObserved=false;padMotionObserved=false;menuFocusGeneration++;controllerFocus.connected(android.os.SystemClock.uptimeMillis());scheduleControllerRecovery()}
    }
    override fun onInputDeviceAdded(deviceId: Int){refreshControllers();android.util.Log.i("RetrOSDisplay","Native controller added; connected=$controllerConnected; focus=${hasWindowFocus()}; resumed=$resumed; paused=$overlay")}
    override fun onInputDeviceChanged(deviceId: Int){padMappers.remove(deviceId);inputRouter.releaseDevice(deviceId);refreshControllers()}
    override fun onInputDeviceRemoved(deviceId: Int){org.retros.console.input.ControllerPageScroll.reset();padMappers.remove(deviceId);inputRouter.removeDevice(deviceId);refreshControllers();showMenu();android.util.Log.i("RetrOSDisplay","Native controller removed; connected=$controllerConnected; focus=${hasWindowFocus()}; resumed=$resumed")}
    private fun updateInput(){
        if(!::session.isInitialized)return
        val state=inputRouter.snapshot()
        val padKeys=state.gamepadKeys-suppressedStylusKeys
        val keys=state.keyboardKeys + if(pendingSelect)padKeys-KeyEvent.KEYCODE_BUTTON_SELECT else padKeys
        if(stylusFocused)session.input(if(ControllerBindings.config.value.confirm in keys) 1 shl 15 else 0)
        else session.input(host.buttonMask(keys) or host.axisMask(state.axisX,state.axisY) or state.touchBits)
    }
    internal fun controllerMenuKey(event: KeyEvent): KeyEvent? {
        if(!org.retros.console.input.NativeControllerProfiles.isPad(event.device))return event
        val code=padMapper(event.device!!).canonicalKey(event.keyCode) ?: return null
        return KeyEvent(event.downTime,event.eventTime,event.action,code,event.repeatCount,event.metaState,event.deviceId,event.scanCode,event.flags,event.source)
    }
    internal fun controllerMenuMotion(event: MotionEvent): Pair<Float,Float> {
        val mapper=event.device?.let(::padMapper) ?: return 0f to 0f
        mapper.motion(event)
        return mapper.menuAxes()
    }
    internal fun controllerMenuAxisButtons(event: MotionEvent): Set<Int> = event.device?.let {padMapper(it).menuAxisButtons()}.orEmpty()
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if(event.action==KeyEvent.ACTION_DOWN)org.retros.console.input.ControllerPageScroll.reset()
        if(!padKeyObserved && org.retros.console.input.NativeControllerProfiles.isPad(event.device)) {
            padKeyObserved=true
            android.util.Log.i("RetrOSDisplay","Native received controller key; display=${window.decorView.display?.displayId}; focus=${hasWindowFocus()}; paused=$overlay")
        }
        if(org.retros.console.input.NativePadCapture.key(event))return true
        if(failure!=null)return super.dispatchKeyEvent(consoleKeyEvent(event) ?: return true)
        if(event.keyCode in setOf(KeyEvent.KEYCODE_F1,KeyEvent.KEYCODE_MENU,KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE) && !overlay) {
            if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0)showMenu();return true
        }
        if(overlay) {
            if(org.retros.console.input.handleTabKey(event,controllerTabStep))return true
            val mapped=controllerMenuKey(event) ?: return true
            if(mapped.keyCode!=event.keyCode && org.retros.console.input.handleTabKey(mapped,controllerTabStep))return true
            return super.dispatchKeyEvent(consoleKeyEvent(mapped) ?: return true)
        }
        val device=event.device
        val pad=event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK) || device?.sources?.let {it and InputDevice.SOURCE_GAMEPAD==InputDevice.SOURCE_GAMEPAD || it and InputDevice.SOURCE_JOYSTICK==InputDevice.SOURCE_JOYSTICK}==true
        if(pad && device!=null){padMapper(device).key(event);syncPad(device)}
        else {
            if(event.keyCode !in HostSettings.allowedInputKeys && event.keyCode !in combo)return super.dispatchKeyEvent(event)
            inputRouter.keyboardKey(event.deviceId,event.keyCode,event.action==KeyEvent.ACTION_DOWN)
        }
        updateHotkeyAndInput()
        return true
    }
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(org.retros.console.input.NativePadCapture.motion(event))return true
        if(!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action!=MotionEvent.ACTION_MOVE)return super.dispatchGenericMotionEvent(event)
        val device=event.device ?: return true
        if(!padMotionObserved && org.retros.console.input.NativeControllerProfiles.isPad(device)) {
            padMotionObserved=true
            android.util.Log.i("RetrOSDisplay","Native received controller motion; display=${window.decorView.display?.displayId}; focus=${hasWindowFocus()}; paused=$overlay")
        }
        padMapper(device).motion(event);syncPad(device)
        val state=inputRouter.snapshot()
        if(overlay){
            if(state.assignedGamepadId==device.id){
                if(org.retros.console.input.ControllerPageScroll.motion(event,controllerTabStep,padMapper(device).mappedRightStick()))return true
                val menuAxes=padMapper(device).menuAxes()
                axis.update(menuAxes.first,menuAxes.second,event.eventTime)?.let {dispatchKeyEvent(KeyEvent(0,it));dispatchKeyEvent(KeyEvent(1,it))}
                menuAxisClicks.update(padMapper(device).menuAxisButtons(includeTabs=true)).forEach {code ->
                    // Synthetic key objects have no physical pad, so the normal dispatch
                    // path keeps these canonical codes without a second profile remap.
                    for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                        dispatchKeyEvent(KeyEvent(action,code))
                }
            }
        }
        else updateHotkeyAndInput()
        return true
    }
    private fun updateHotkeyAndInput() {
        val pressed=inputRouter.snapshot().gamepadKeys
        suppressedStylusKeys = suppressedStylusKeys.intersect(pressed)
        val active=setOf("capture_screenshot","capture_video").filter {kind->
            val keys=snapshot.optString(kind).split(',').mapNotNull(String::toIntOrNull).toSet()
            keys.size==2 && pressed.containsAll(keys)
        }.toSet()
        val complete=pressed.containsAll(combo)
        val focusDown=stylusChord.isNotEmpty() && pressed.containsAll(stylusChord)
        val select=KeyEvent.KEYCODE_BUTTON_SELECT
        // Select is the default shortcut modifier. Deliver a solo tap on release so opening
        // the touchscreen cannot also open a game's inventory or advance its title screen.
        if(pendingSelect && select !in pressed && !stylusFocused && !overlay)
            session.input(host.buttonMask(setOf(select)))
        pendingSelect=!stylusFocused && select in stylusChord && select !in suppressedStylusKeys &&
            pressed.size==1 && select in pressed
        if(!complete && active.isEmpty() && focusDown && !stylusChordDown && !overlay && session.status.value.ready) {
            suppressedStylusKeys = suppressedStylusKeys + pressed
            setStylusFocus(!stylusFocused)
        }
        stylusChordDown=focusDown
        for(kind in active-captureKeys)capture(kind)
        captureKeys=active
        if(complete && !comboLatched){comboLatched=true;showMenu()} else updateInput()
        if(!complete)comboLatched=false
    }
    @Composable private fun Content() {
        ConsoleTheme(theme,scale) {
            val token=LocalTokens.current
            var backupMessage by rememberSaveable {mutableStateOf("")}
            val backups=rememberNativeBackupPickers(currentSession={
                if(destroyed || isFinishing || exitPending || !owner.uiAttachment.owns(uiToken) || !::session.isInitialized || owner.session!==session) null
                else session.status.value.let {if(it.ready && !it.closed && it.error==null)"$nativeToken:${owner.backupIdentity}" else null}
            },onResult={request,uri->
                backupMessage=""
                when(request.operation){
                    NativeBackupOperation.EXPORT_STATE->session.exportState(request.slot!!,uri)
                    NativeBackupOperation.IMPORT_STATE->session.importState(request.slot!!,uri)
                    NativeBackupOperation.EXPORT_BATTERY->session.exportBattery(uri)
                    NativeBackupOperation.IMPORT_BATTERY->session.importBattery(uri)
                }
            },onRejected={backupMessage=it})
            val displays=rememberFrontendDisplays()
            val external=presentationDisplay(displays.currentId,displays.flags)
            val touchEdge=org.retros.console.frontend.externalControlEdge(external)
            val insets=frontendInsets(external,WindowInsets.safeDrawing,WindowInsets.systemBars,WindowInsets.ime)
            if(failure!=null)Box(Modifier.fillMaxSize().background(token.background).windowInsetsPadding(insets),contentAlignment=Alignment.Center) {
                Panel(Modifier.widthIn(max=700.dp).padding(24.dp)){Text(failure!!);ConsoleButton("Return to library",{
                    val dock=org.retros.console.display.ConsoleDock
                    dock.open(this@NativeGameActivity,dock.target(this@NativeGameActivity))
                    finish();if(exitPending)android.os.Process.killProcess(android.os.Process.myPid())
                })}
            } else key(sessionGeneration) {
                val state by session.status.collectAsStateWithLifecycle()
                val controller by ControllerBindings.config.collectAsStateWithLifecycle()
                val savedStates by session.savedStates.collectAsStateWithLifecycle()
                val ps2Patches by session.ps2Patches.collectAsStateWithLifecycle()
                val menuFocus=remember {FocusRequester()}
                LaunchedEffect(overlay,state.ready,menuFocusGeneration) {
                    if(overlay && state.ready && state.error==null && !exitPending && switchPending==null && dialogs.isEmpty()) {
                        withFrameNanos { }
                        runCatching {menuFocus.requestFocus()}
                    }
                }
                val documents=remember(snapshot){org.retros.console.library.GameMedia.decode(snapshot.optString("media")).filter {it.kind=="guide" || it.kind=="manual"}}
                var document by remember {mutableStateOf<org.retros.console.library.MediaFile?>(null)}
                document?.let {org.retros.console.frontend.MediaReader(it){document=null}}
                var chooseBackupSlot by rememberSaveable {mutableStateOf(false)}
                var confirmReset by rememberSaveable {mutableStateOf(false)}
                if(confirmReset)ConsoleDialog(onDismissRequest={confirmReset=false},title={Text("Reset game?")},text={Text("Restart this game from its title screen? Unsaved progress will be lost. Saved states and in-game saves are kept.")},confirmButton={ConsoleButton("Reset",{confirmReset=false;session.reset()},primary=true)},dismissButton={ConsoleButton("Cancel",{confirmReset=false})})
                if(chooseBackupSlot)org.retros.console.frontend.SelectionDialog("Save slot",(0 until StateGallery.SLOT_COUNT).map {slot->
                    slot.toString() to (savedStates.firstOrNull {it.slot==slot}?.title ?: if(slot==StateGallery.RESUME_SLOT)"Resume · empty" else "State ${slot+1} · empty")
                },backups.slot.toString(),{backups.selectSlot(it.toInt());chooseBackupSlot=false},{chooseBackupSlot=false})
                var coreOptionMessage by rememberSaveable {mutableStateOf("")}
                var resettingCore by remember(sessionGeneration){mutableStateOf(false)}
                val effectiveOptions=remember(sessionGeneration){owner.effectiveOptions.apply {
                    if(owner.optionsSession!==session){clear();snapshot.getJSONObject("options").let {j->j.keys().forEach {key->put(key,j.getString(key))}};owner.optionsSession=session}
                }}
                fun changeCoreOption(key:String,value:String) {
                    if(resettingCore)return
                    val restart=core.coreOptions.byKey.getValue(key).restartRequired
                    if(!restart)session.coreOption(key,value)
                    effectiveOptions[key]=value
                    coreOptionMessage=if(restart)"Saving for the next launch…" else "Saving for this game…"
                    NativeControlClient.coreProfile(applicationContext,nativeToken,core,key,value){ok->
                        coreOptionMessage=when {
                            ok && restart -> "Saved for this game. Relaunch to apply."
                            ok -> "Applied and saved for this game."
                            restart -> "Could not save this change. Please try again."
                            else -> "Applied for this session. Could not save for future launches."
                        }
                    }
                }
                val recordPermission=android.Manifest.permission.RECORD_AUDIO
                val requestMic=androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
                    coreOptionMessage=if(granted)"Microphone enabled. Relaunch the game to use it." else "Device microphone access is off."
                }
                BackHandler {if(overlay && menuPage!="Game")menuPage="Game" else if(overlay && state.ready && state.error==null && !exitPending && switchPending==null)resumeGame() else showMenu()}
                BoxWithConstraints(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).windowInsetsPadding(insets)) {
                    val density=androidx.compose.ui.platform.LocalDensity.current
                    val gameSystem=snapshot.optString("system",core.systems.first())
                    val touchLayout=if(gameSystem=="wii")when(state.inputLayout){2->"wii-sideways";3->"wii-classic";4->"wii-remote";else->"wii"} else gameSystem
                    val touchHeight=minOf(maxHeight*.35f,220.dp)
                    val full3ds=core.id=="azahar" && effectiveOptions["citra_layout_option"] in setOf("single_screen","picture_in_picture")
                    val reserveTouch=(gameSystem=="nds" || (gameSystem=="n3ds" && !full3ds)) && !controllerConnected && !overlay
                    val videoTop=if(reserveTouch)with(density){64.dp.toPx()}.toInt() else 0
                    val availableHeight=if(reserveTouch)(constraints.maxHeight-videoTop-with(density){touchHeight.toPx()}.toInt()).coerceAtLeast(1) else constraints.maxHeight.coerceAtLeast(1)
                    val coreAspect=if(core.id=="armsx2" && effectiveOptions["armsx2_aspect_ratio"]=="Stretch")
                        constraints.maxWidth.toDouble()/availableHeight else state.aspect.toDouble()
                    val viewport=host.viewport(constraints.maxWidth.coerceAtLeast(1),availableHeight,state.width,state.height,coreAspect)
                    val videoWidth=with(density){viewport.width.toDp()};val videoHeight=with(density){viewport.height.toDp()}
                    val videoOffset=with(density){(videoTop+(availableHeight-viewport.height)/2).toDp()}
                    val videoModifier=Modifier.width(videoWidth).height(videoHeight).align(Alignment.TopCenter).offset(y=videoOffset)
                    val surfaceSession=remember(sessionGeneration){session}
                    val independentRenderer=core.id in standaloneRenderers
                    NativeGameVideo(surfaceSession,host.shader,
                        if(independentRenderer)viewport.width else state.width,
                        if(independentRenderer)viewport.height else state.height,state.aspect,state.targetFps.toFloat(),videoModifier,shaderRetry,
                        { view, available ->
                            if(session===surfaceSession) {
                                if(available){gameSurface=view;currentSurface=view.holder.surface}
                                else if(gameSurface===view){gameSurface=null;currentSurface=null}
                                reportDisplay()
                            }
                        },{notice->
                            if(notice.isNotEmpty() && notice!=shaderMessage)android.widget.Toast.makeText(this@NativeGameActivity,notice,android.widget.Toast.LENGTH_LONG).show()
                            shaderMessage=notice
                        })
                    if(!overlay && state.error==null) {
                        val left=(constraints.maxWidth-viewport.width)/2
                        val top=videoTop+(availableHeight-viewport.height)/2
                        val inputArea=IntRect(left,top,left+viewport.width,top+viewport.height)
                        val controlHeight=if(reserveTouch)touchHeight else minOf(maxHeight*.55f,240.dp)
                        val noticeTop=if(maxWidth<600.dp)58.dp else 12.dp
                        val tileAtTopRight=full3ds && (stylusFocused || effectiveOptions["citra_layout_option"]=="picture_in_picture") &&
                            effectiveOptions["citra_pip_corner"]=="top_right"
                        Box(if(full3ds)Modifier.fillMaxSize().threeDsPointer(inputArea,session::pointer) else Modifier.fillMaxSize()) {
                            if(full3ds)Box(videoModifier.semantics {contentDescription="3DS touchscreen"})
                            else if(gameSystem in setOf("nds","n3ds","wii","wiiu"))NativeGamePointer(gameSystem,videoModifier){x,y,pressed,mouse->session.pointer(x,y,pressed,mouse && gameSystem=="n3ds")}
                            NativeMetricsOverlay(state,host,core.id)
                            Row(Modifier.align(if(tileAtTopRight)Alignment.TopStart else Alignment.TopEnd).padding(start=12.dp,end=12.dp,top=maxOf(12.dp,touchEdge)),
                                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                if(stylusFocused) Text("Stylus · "+ControllerBindings.label(controller.confirm)+" to tap",
                                    Modifier.background(token.background,androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(horizontal=10.dp,vertical=4.dp),color=token.secondaryText)
                                org.retros.console.frontend.BatteryStatus();ConsoleButton("Menu",::showMenu)
                            }
                            if(!controllerConnected)NativeTouchControls(touchLayout,Modifier.align(Alignment.BottomCenter).fillMaxWidth().absolutePadding(left=touchEdge).height(controlHeight),
                                n64Alternate=effectiveOptions["mupen64plus-alt-map"]=="True",passThroughUnused=full3ds,onAnalog={lx,ly,rx,ry->session.analog(lx,ly,rx,ry)}) {mask->
                                repeat(16){inputRouter.touchButton(it,mask and (1 shl it)!=0)};updateInput()
                            }
                            if(state.ready && !exitPending) AchievementCapsule(session.achievementNotices,
                                Modifier.align(Alignment.TopCenter).padding(start=8.dp,end=8.dp,top=noticeTop))
                        }
                    }
                    org.retros.console.theme.MenuPresence(overlay || !state.ready || state.error!=null || exitPending) {
                        val playable=state.ready && state.error==null && !exitPending && switchPending==null
                                val statusLabel=when {
                                    state.error!=null || state.closed->"Stopped"
                                    exitPending->"Stopping"
                                    stateLoadTicket!=null->"Loading state…"
                                    state.ready && state.paused->if(state.fps>0)(if(core.id=="dolphin")"Paused · %.1f VI/s" else "Paused · %.1f FPS").format(state.fps) else "Paused"
                                    state.ready->(if(core.id=="dolphin")"%.1f VI/s" else "%.1f FPS").format(state.fps)
                                    else->"Loading"
                                }
                        NativePauseSheet(snapshot.getString("title"),"${core.displayName} · $statusLabel",state.ready,
                            if(playable)pauseTabs else emptyList(),menuPage,{menuPage=it},{stepPauseTab(it,false)},tabFocusRequest,
                            if(playable)::resumeGame else null,menuFocus,touchEdge) {
                                (state.error ?: state.message).takeIf {it.isNotBlank()}?.let {Text(it,color=if(state.error==null)token.muted else token.error,fontSize=13.sp)}
                                if(backupMessage.isNotBlank())Text(backupMessage,color=token.muted)
                                if(controllerRecoveryHint)Text("Controller reconnected. If controls remain on the phone, open RetrOS Settings → Controllers → Android controller access to enable optional focus recovery. The game stays paused.",color=token.muted)
                                if(displayRecoveryMessage.isNotEmpty())Text(displayRecoveryMessage,color=token.muted)
                                if(switchPending!=null) {
                                    Text("Switch to the selected game?")
                                    ActionStrip {
                                        if("serialize" in core.capabilities)IconAction("Save state and switch",Icons.Outlined.Save,::saveAndExitGame)
                                        IconAction("Switch without a state",Icons.Outlined.ExitToApp,::exitGame)
                                        IconAction("Keep playing",Icons.Outlined.PlayArrow,{discardRequest(switchPending);switchPending=null},primary=true)
                                    }
                                } else if(playable) {
                                    if(menuPage=="Settings"){
                                        if(hostMessage.isNotBlank())Text(hostMessage,color=token.muted)
                                        val achievements by session.achievementStatus.collectAsStateWithLifecycle()
                                        if(achievements.isNotBlank())Text(achievements,color=token.muted)
                                        org.retros.console.frontend.NativeHostSettingsPanel(host,hostScope,::changeHost,{hostScope=it},{changeHost(null)},onControllerProfileSaved={releaseInput();padMappers.clear()},coreId=core.id,onShaders={menuPage="Shaders"})
                                    }else if(menuPage=="Shaders"){
                                        val recording by captureRecording.collectAsStateWithLifecycle()
                                        val titles=listOf("Session","Game","Core")
                                        org.retros.console.frontend.ChoiceRow("Save changes for",titles,hostScope.name.lowercase().replaceFirstChar(Char::uppercase)) {hostScope=CoreSettingsLayer.valueOf(it.uppercase(java.util.Locale.ROOT))}
                                        if(hostScope!=CoreSettingsLayer.SESSION) ConsoleButton("Save current preset for this ${hostScope.name.lowercase(java.util.Locale.ROOT)}",{applyShader(host.shader)},enabled=!recording)
                                        org.retros.console.frontend.ShaderSettingsPanel(host.shader,::applyShader,::inheritShader,!recording,shaderMessage)
                                        if(shaderMessage.isNotBlank())ConsoleButton("Retry preset",{shaderRetry++},enabled=!recording)
                                        if(hostMessage.isNotBlank())Text(hostMessage,color=token.muted)
                                    }else if(menuPage=="Core"){
                                        ActionStrip {
                                            ConsoleButton("Video shaders",{menuPage="Shaders"})
                                            ConsoleButton("Return to defaults",{
                                                resettingCore=true
                                                NativeControlClient.resetCoreProfile(applicationContext,nativeToken,core){inherited->
                                                    resettingCore=false
                                                    if(inherited==null){coreOptionMessage="Could not restore this game's settings. Try again."}
                                                    else {
                                                        val previous=effectiveOptions.toMap()
                                                        val restart=(previous.keys+inherited.keys).any {key->
                                                            previous[key]!=inherited[key] && core.coreOptions.byKey.getValue(key).restartRequired}
                                                        session.restoreCoreOptions(previous,inherited)
                                                        effectiveOptions.clear();effectiveOptions.putAll(inherited)
                                                        coreOptionMessage=if(restart)"Game defaults restored. Relaunch to apply restart-only settings." else "Game defaults restored."
                                                    }
                                                }
                                            },enabled=!resettingCore)
                                        }
                                        if(core.id=="armsx2")FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                            ConsoleButton("Patches for this game",{
                                                session.inspectPs2Patches();menuPage="Game patches"
                                            })
                                        }
                                        if(core.id=="azahar") {
                                            ConsoleButton("Patches for this game",{menuPage="Game patches"},compact=true)
                                            if(effectiveOptions["citra_input_type"]=="frontend" && checkSelfPermission(recordPermission)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                                                ConsoleButton("Allow device microphone",{requestMic.launch(recordPermission)},compact=true)
                                        }
                                        if(coreOptionMessage.isNotBlank())Text(coreOptionMessage,color=token.secondaryText)
                                        NativeCoreOptionsPanel(core.coreOptions,effectiveOptions,::changeCoreOption)
                                    }else{
                                    if(menuPage=="Game patches" && core.id=="azahar") {
                                        ConsoleButton("Core options",{menuPage="Core"},compact=true)
                                        org.retros.console.frontend.AzaharPatchPanel(snapshot.getString("game"))
                                    }else if(menuPage=="Game patches" && core.id=="armsx2") {
                                        val patches=ps2Patches
                                        ConsoleButton("Core options",{menuPage="Core"})
                                        if(patches==null)Text("Reading game patches…")
                                        else {
                                            Text("${patches.game} · ${patches.crc}")
                                            Text("${patches.active} active game patches · ${patches.cheats} active cheats",color=token.secondaryText)
                                            if(patches.groups.isEmpty())Text("No named patches match this game. Import a collection or PNACH file in Storage & BIOS.")
                                            patches.groups.forEach { group ->
                                                if(group.automatic)Text("${group.name} · ${if(group.enabled)"On" else "Off"} · Core options → Patches")
                                                else ConsoleButton("${if(group.cheat)"Cheat · " else ""}${group.name} · ${if(group.enabled)"On" else "Off"}",{
                                                    session.inspectPs2Patches(group)
                                                },enabled=!group.cheat || effectiveOptions["armsx2_cheats"]=="enabled")
                                            }
                                            if(patches.groups.any {it.cheat} && effectiveOptions["armsx2_cheats"]!="enabled")Text("Enable cheats in Core options → Patches to select individual cheats.")
                                        }
                                    }else if(menuPage=="Display") {
                                        if(core.id=="azahar") {
                                            ThreeDsScreenPanel(core.coreOptions,effectiveOptions,stylusChord,ControllerBindings.label(controller.confirm),::changeCoreOption)
                                            if(coreOptionMessage.isNotBlank())Text(coreOptionMessage,color=token.secondaryText)
                                        }
                                        NativePhoneDisplayPanel(nativeToken)
                                    }else if(menuPage=="States") {
                                        if("serialize" in core.capabilities)org.retros.console.frontend.SavedStatesPanel(savedStates,{loadAndPlay(it.request())},session::deleteState,session::renameState,session::save,compact=true,loadEnabled=stateLoadTicket==null)
                                        else Text("This core uses in-game saves and does not support save states.",color=token.muted)
                                    }else if(menuPage=="Backups") {
                                        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                            if("serialize" in core.capabilities)ConsoleButton(savedStates.firstOrNull {it.slot==backups.slot}?.title ?: if(backups.slot==StateGallery.RESUME_SLOT)"Resume" else "State ${backups.slot+1}",{chooseBackupSlot=true},enabled=!backups.pending)
                                            if("serialize" in core.capabilities){ConsoleButton("Export state",{backups.launch(NativeBackupOperation.EXPORT_STATE)},enabled=!backups.pending);ConsoleButton("Import state",{backups.launch(NativeBackupOperation.IMPORT_STATE)},enabled=!backups.pending)}
                                            if("save-ram" in core.capabilities) {
                                                ConsoleButton(if(core.id=="armsx2")"Export memory cards" else "Back up in-game saves",{backups.launch(NativeBackupOperation.EXPORT_BATTERY)},enabled=!backups.pending)
                                                ConsoleButton(if(core.id=="armsx2")"Import memory cards" else "Restore in-game saves",{backups.launch(NativeBackupOperation.IMPORT_BATTERY)},enabled=!backups.pending)
                                            }
                                        }
                                        if(core.id=="dolphin")Text("GameCube memory cards are kept automatically. Use save-state exports for portable position backups.",color=token.muted)
                                    }else {
                                        val recording by captureRecording.collectAsStateWithLifecycle()
                                        val actionCount=3+documents.size+(if("reset" in core.capabilities)1 else 0)
                                        ActionStrip(maxItems=if(actionCount>4)(actionCount+1)/2 else actionCount) {
                                            IconAction("Screenshot",Icons.Outlined.PhotoCamera,{capture("capture_screenshot")})
                                            IconAction(if(recording)"Stop recording" else "Record video",if(recording)Icons.Outlined.Stop else Icons.Outlined.Videocam,{capture("capture_video")},selected=recording)
                                            IconAction(if(host.metricsEnabled)"Metrics on" else "Metrics off",Icons.Outlined.BarChart,{changeHost(host.copy(metricsEnabled=!host.metricsEnabled))},selected=host.metricsEnabled)
                                            if("reset" in core.capabilities)IconAction("Reset game",Icons.Outlined.Refresh,{confirmReset=true})
                                            documents.forEach {doc->
                                                val label=if(documents.count {it.kind==doc.kind}>1)doc.name else if(doc.kind=="manual")"Open manual" else "Open guide"
                                                IconAction(label,if(doc.kind=="manual")Icons.Outlined.MenuBook else Icons.Outlined.Map,{document=doc})
                                            }
                                        }
                                        androidx.compose.material3.HorizontalDivider(color=token.border)
                                        ActionStrip {
                                            if("serialize" in core.capabilities)IconAction("Save state and exit",Icons.Outlined.Save,::saveAndExitGame)
                                            IconAction(if("serialize" in core.capabilities)"Exit without saving a state" else "Exit game",Icons.Outlined.ExitToApp,::exitGame)
                                        }
                                        Text("In-game saves are kept.",color=token.muted,fontSize=12.sp)
                                    }
                                    }
                                } else if(state.error!=null) {ConsoleButton("Retry",{NativeSessionGuard(java.io.File(filesDir,"native-session-health"),core.id).retry();startSession()},enabled=state.closed);ConsoleButton("Return to library",::exitGame)}
                                else if(!exitPending)ConsoleButton("Cancel",::exitGame)
                        }
                    }
                }
            }
        }
    }

}
