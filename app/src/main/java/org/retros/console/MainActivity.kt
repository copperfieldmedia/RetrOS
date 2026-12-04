package org.retros.console

import android.os.Bundle
import android.view.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.retros.console.frontend.RetrosApp
import org.retros.console.input.AxisNavigator

open class MainActivity: ComponentActivity(),android.hardware.input.InputManager.InputDeviceListener {
    private val vm: AppViewModel by viewModels()
    private var frontend=false
    private var recoveryPending=false
    private var inputRegistered=false
    private var pendingHomeGame=false
    val homeRequests=MutableStateFlow(0)
    private val axis=AxisNavigator()
    internal val colourWheelStick = org.retros.console.input.ColourWheelStick(this)
    private val controllers=mutableSetOf<Int>()
    private val inputManager by lazy {getSystemService(android.hardware.input.InputManager::class.java)}
    internal val controllerFocus by lazy {org.retros.console.display.ControllerFocusRecovery(this)}
    internal fun gameLaunchPending()=frontend && vm.launching.value
    internal fun returningHomeToGame()=intent.getBooleanExtra("retros.home",false) && org.retros.console.display.ExternalDisplayManager.from(this)?.hasNativeSession()==true
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (this !is HdmiConsoleActivity) {
            val dock = org.retros.console.display.ConsoleDock
            val target = runCatching { dock.target(this) }.getOrDefault(0)
            if (target > 0 && runCatching { dock.open(this, target, intent) }.isSuccess) {
                finish()
                return
            }
        }
        val permitted=runCatching {org.retros.console.startup.StartupGuard.begin(this,intent.getBooleanExtra("retros.retry_startup",false))}.getOrDefault(false)
        intent.removeExtra("retros.retry_startup")
        if(!permitted || (application as RetrosApplication).startupFailed) {recoveryPending=true;return}
        try {vm.ready.value;frontend=true}catch(_: Exception){recoveryPending=true;return}
        // Match the starting window before the first Compose frame. Phone content
        // applies its own camera-safe insets; external windows use the whole surface.
        if(android.os.Build.VERSION.SDK_INT>=30)window.attributes=window.attributes.apply {
            layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if(android.os.Build.VERSION.SDK_INT>=28)window.attributes=window.attributes.apply {
            layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowInsetsControllerCompat(window,window.decorView).apply { hide(WindowInsetsCompat.Type.systemBars()); systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        setContent { RetrosApp(vm) }
        lifecycleScope.launch {
            val loaded=withTimeoutOrNull(30_000) {combine(vm.ready,vm.startupError){ready,error -> ready to error}.first {it.first || it.second}}
            if(loaded?.first!=true){requestRecovery();return@launch}
            delay(10_000)
            runCatching {org.retros.console.startup.StartupGuard.healthy(this@MainActivity)}
        }
    }
    private fun requestRecovery() {recoveryPending=true;if(lifecycle.currentState==androidx.lifecycle.Lifecycle.State.RESUMED && hasWindowFocus())recover()}
    private fun releaseFrontend() {
        controllerFocus.pause()
        if(frontend){runCatching {org.retros.console.display.ExternalDisplayManager.from(this)?.background(this)};vm.cancelLaunch()}
        if(inputRegistered){inputManager.unregisterInputDeviceListener(this);inputRegistered=false}
    }
    private fun recover() {
        releaseFrontend();frontend=false;recoveryPending=false
        if(org.retros.console.startup.ConsoleLauncher.recovery(this))finish()
        else setContentView(android.widget.LinearLayout(this).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            addView(android.widget.Button(this@MainActivity).apply {text="Open recovery";setOnClickListener {requestRecovery()}})
            addView(android.widget.Button(this@MainActivity).apply {text="Android settings";setOnClickListener {org.retros.console.startup.ConsoleLauncher.leave(this@MainActivity,android.content.Intent(android.provider.Settings.ACTION_SETTINGS))}})
        })
    }
    public override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent);setIntent(intent)
        val explicitRetry=intent.getBooleanExtra("retros.retry_startup",false)
        if(intent.getBooleanExtra("retros.retry_startup",false) && (!frontend || !vm.ready.value || vm.startupError.value)) {
            releaseFrontend();frontend=false;recoveryPending=false
            // A deliberate retry must not reuse a failed or stalled ViewModel.
            // Library repositories and persisted data are untouched.
            viewModelStore.clear();recreate();return
        }
        intent.removeExtra("retros.retry_startup")
        if(intent.getBooleanExtra("retros.home",false)) {
            pendingHomeGame=!explicitRetry && org.retros.console.display.ExternalDisplayManager.from(this)?.hasNativeSession()==true
            android.util.Log.i("RetrOSDisplay","HOME entry received; returningGame=$pendingHomeGame; explicitRetry=$explicitRetry")
            if(pendingHomeGame)window.decorView.post {returnHomeGame()}
            else {homeRequests.value++;if(frontend)vm.quickMenu.value=false}
        }
    }
    private fun returnHomeGame() {
        if(!pendingHomeGame || !frontend || !hasWindowFocus() || lifecycle.currentState!=androidx.lifecycle.Lifecycle.State.RESUMED)return
        pendingHomeGame=false
        if(org.retros.console.display.ExternalDisplayManager.from(this)?.returnNativeFromHome()!=true)homeRequests.value++
    }
    override fun onResume() {super.onResume();if(recoveryPending){if(hasWindowFocus())recover();return};if(!frontend)return;controllerFocus.resume();org.retros.console.display.ExternalDisplayManager.from(this)?.foreground(this);vm.libraryMonitor.foreground(true);vm.refreshPlayHistory();vm.refreshEmulators();vm.autoReceive();inputManager.registerInputDeviceListener(this,null);inputRegistered=true;refreshControllers();returnHomeGame()}
    override fun onPause() {if(frontend)vm.libraryMonitor.foreground(false);colourWheelStick.reset();org.retros.console.input.ControllerPageScroll.reset();releaseFrontend();super.onPause()}
    override fun onWindowFocusChanged(hasFocus: Boolean) {super.onWindowFocusChanged(hasFocus);if(!hasFocus){colourWheelStick.reset();org.retros.console.input.ControllerPageScroll.reset()};controllerFocus.windowFocus(hasFocus);if(hasFocus && recoveryPending && lifecycle.currentState==androidx.lifecycle.Lifecycle.State.RESUMED)recover();if(hasFocus)returnHomeGame()}
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {super.onTopResumedActivityChanged(isTopResumedActivity);controllerFocus.topResumed(isTopResumedActivity)}
    override fun onUserLeaveHint(){controllerFocus.userLeave();super.onUserLeaveHint()}
    override fun onDestroy(){controllerFocus.destroy();super.onDestroy()}
    internal fun controllerDialog(window: Window,attached: Boolean)=controllerFocus.dialog(window,attached)
    private fun refreshControllers() {
        val snapshot=org.retros.console.input.PhysicalControllers.snapshot(InputDevice.getDeviceIds().asIterable().mapNotNull {id ->InputDevice.getDevice(id)?.let {org.retros.console.input.PhysicalControllers.Device(id,it.name,it.sources,it.isVirtual)}})
        controllers.clear();controllers.addAll(snapshot.keys);vm.connectedControllers.value=snapshot.values.sorted()
    }
    override fun onInputDeviceAdded(id: Int) {refreshControllers();if(id in controllers)controllerFocus.controllerConnected()}
    override fun onInputDeviceChanged(id: Int) {colourWheelStick.reset(id);axis.reset();refreshControllers()}
    override fun onInputDeviceRemoved(id: Int) {colourWheelStick.reset(id);org.retros.console.input.ControllerPageScroll.reset();controllerFocus.cancel();if(id in controllers){axis.reset();vm.input.value="Controller disconnected. Keyboard and touch remain available.";vm.notify("Controller disconnected. Reconnect it, or continue using keyboard or touch.")};refreshControllers()}
    // Public android.app.Activity callback. androidx.core's inherited RestrictTo
    // annotation incorrectly flags overriding this framework input entry point.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if(event.action==KeyEvent.ACTION_DOWN)org.retros.console.input.ControllerPageScroll.reset()
        if(!frontend)return super.dispatchKeyEvent(event)
        if(org.retros.console.input.NativePadCapture.key(event))return true
        if(org.retros.console.input.ControllerBindings.captureEvent(event))return true
        if(org.retros.console.frontend.quickMenuKey(event.keyCode)) {if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0)vm.quickMenu.value=!vm.quickMenu.value;return true}
        if(org.retros.console.input.handleTabKey(event,org.retros.console.input.ControllerBindings::stepTab))return true
        if(event.action==KeyEvent.ACTION_DOWN) vm.input.value="${KeyEvent.keyCodeToString(event.keyCode)} · device ${event.deviceId}"
        val mapped=org.retros.console.input.consoleKeyEvent(event) ?: return true
        return super.dispatchKeyEvent(mapped)
    }
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(frontend) {
            if(org.retros.console.input.NativePadCapture.motion(event))return true
            val wheel = colourWheelStick.motion(event) { code ->
                for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    dispatchKeyEvent(KeyEvent(event.downTime,event.eventTime,action,code,0,0,event.deviceId,0,0,InputDevice.SOURCE_DPAD))
                }
            }
            val page = org.retros.console.input.ControllerPageScroll.motion(event,org.retros.console.input.ControllerBindings::stepTab)
            if(wheel || page)return true
        }
        return super.dispatchGenericMotionEvent(event)
    }
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if(!frontend)return super.onGenericMotionEvent(event)
        if(org.retros.console.input.NativePadCapture.motion(event))return true
        if(event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && event.action==MotionEvent.ACTION_MOVE) {
            val x=event.getAxisValue(MotionEvent.AXIS_HAT_X).takeIf { kotlin.math.abs(it)>.2f } ?: event.getAxisValue(MotionEvent.AXIS_X)
            val y=event.getAxisValue(MotionEvent.AXIS_HAT_Y).takeIf { kotlin.math.abs(it)>.2f } ?: event.getAxisValue(MotionEvent.AXIS_Y)
            vm.input.value="Stick X %.2f · Y %.2f · device %d".format(x,y,event.deviceId)
            axis.update(x,y,event.eventTime)?.let { key -> dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,key)); dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,key)) }
            return true
        }
        return super.onGenericMotionEvent(event)
    }
}
