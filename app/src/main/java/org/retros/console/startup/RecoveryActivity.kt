package org.retros.console.startup

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.*
import org.retros.console.MainActivity

/** An independent, small process: usable even if Room, DataStore, Koin or the theme cannot load. */
open class RecoveryActivity: androidx.activity.ComponentActivity() {
    private val axis=org.retros.console.input.AxisNavigator()
    private var first: Button?=null
    private val recoveryScale: Float get() {
        val metrics=resources.displayMetrics
        @Suppress("DEPRECATION") val displayId=runCatching {windowManager.defaultDisplay.displayId}.getOrDefault(0)
        val external=displayId>0
        return if(external)minOf(2f,metrics.widthPixels/metrics.density/760f,metrics.heightPixels/metrics.density/600f).coerceAtLeast(1f) else 1f
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this,object: androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {Toast.makeText(this@RecoveryActivity,"Choose Android settings or another launcher to leave.",Toast.LENGTH_SHORT).show()}
        })
        if(android.os.Build.VERSION.SDK_INT>=30)window.attributes=window.attributes.apply {
            layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,true)
        androidx.core.view.WindowInsetsControllerCompat(window,window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior=androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        render()
    }
    private fun dp(value: Int)=(value*resources.displayMetrics.density*recoveryScale).toInt()
    protected fun render() {
        first=null
        val root=android.widget.FrameLayout(this).apply {
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.rgb(16,37,48),Color.rgb(8,18,29),Color.rgb(16,19,36)))
        }
        val scroll=ScrollView(this).apply {isFillViewport=false}
        val column=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(24),dp(24),dp(24))}
        fun text(label: String,size: Float) {column.addView(TextView(this).apply {text=label;textSize=size*recoveryScale;setTextColor(Color.WHITE);setPadding(0,dp(8),0,dp(14))})}
        fun button(label: String,action: ()->Unit) {
            val view=Button(this).apply {
                text=label;isAllCaps=false;textSize=18f*recoveryScale;setTextColor(Color.WHITE);minHeight=dp(56);isFocusable=true
                background=StateListDrawable().apply {
                    fun shape(color: Int,border: Int)=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        intArrayOf(androidx.core.graphics.ColorUtils.blendARGB(color,Color.WHITE,.065f),color)).apply {
                        cornerRadius=dp(12).toFloat();setStroke(dp(2),border)
                    }
                    addState(intArrayOf(android.R.attr.state_focused),shape(Color.rgb(26,73,91),Color.CYAN))
                    addState(intArrayOf(android.R.attr.state_pressed),shape(Color.rgb(26,73,91),Color.CYAN))
                    addState(intArrayOf(),shape(Color.rgb(21,36,51),Color.rgb(65,92,110)))
                }
                setOnClickListener {action()}
            }
            column.addView(view,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(12)})
            if(first==null)first=view
        }
        fun open(intent: Intent) {if(!ConsoleLauncher.leave(this,intent))Toast.makeText(this,"Android could not open that screen.",Toast.LENGTH_LONG).show()}
        val docked=this is HomeEntryActivity && org.retros.console.display.ConsoleDock.target(this)>0
        text(if(docked)"RetrOS · Android settings" else if(this is HomeEntryActivity)"RetrOS" else "RetrOS recovery",28f)
        if(!docked)text("Your games, saves and accounts are kept. Use Android settings or another launcher, or retry the frontend.",16f)
        button(if(docked)"Return to TV" else if(this is HomeEntryActivity)"Open RetrOS" else "Retry RetrOS") {
            if(openFrontend(!docked) && this !is HomeEntryActivity)finish()
        }
        button("Android settings") {open(Intent(Settings.ACTION_SETTINGS))}
        button("Change default Home") {open(Intent(Settings.ACTION_HOME_SETTINGS))}
        ConsoleLauncher.alternatives(this).forEach {(component,label) ->
            button("Open $label") {open(ConsoleLauncher.alternateIntent(component,packageName))}
        }
        if(!docked)text("D-pad / arrows to move · A / Enter to select. Home may return to RetrOS until you change the default.",14f)
        scroll.addView(column)
        root.addView(scroll,android.widget.FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels,dp(680)),-1,Gravity.CENTER))
        setContentView(root);first?.requestFocus()
    }
    protected fun openFrontend(retry: Boolean=false)=ConsoleLauncher.leave(this,Intent(this,MainActivity::class.java)
        .putExtra("retros.retry_startup",retry).putExtra("retros.home",this is HomeEntryActivity)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val mapped=when(event.keyCode) {KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_BUTTON_START -> KeyEvent.KEYCODE_DPAD_CENTER;KeyEvent.KEYCODE_BUTTON_B,KeyEvent.KEYCODE_ESCAPE -> KeyEvent.KEYCODE_BACK;else -> event.keyCode}
        // The registered Back callback keeps the exit choices visible, including gesture Back.
        return super.dispatchKeyEvent(if(mapped==event.keyCode)event else KeyEvent.changeAction(KeyEvent(event.downTime,event.eventTime,event.action,mapped,event.repeatCount,event.metaState,event.deviceId,event.scanCode,event.flags,event.source),event.action))
    }
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if(event.isFromSource(InputDevice.SOURCE_JOYSTICK) && event.action==MotionEvent.ACTION_MOVE) {
            val x=event.getAxisValue(MotionEvent.AXIS_HAT_X).takeIf {kotlin.math.abs(it)>.2f} ?: event.getAxisValue(MotionEvent.AXIS_X)
            val y=event.getAxisValue(MotionEvent.AXIS_HAT_Y).takeIf {kotlin.math.abs(it)>.2f} ?: event.getAxisValue(MotionEvent.AXIS_Y)
            axis.update(x,y,event.eventTime)?.let {dispatchKeyEvent(KeyEvent(0,it));dispatchKeyEvent(KeyEvent(1,it))}
            return true
        }
        return super.onGenericMotionEvent(event)
    }
}

/** HOME itself stays on Android's primary Home task. The frontend remains a normal, movable task.
 * Never forward onResume: returning from Settings or a failed frontend must leave usable controls. */
class HomeEntryActivity: RecoveryActivity() {
    private val controllerFocus by lazy {HomeControllerFocus(this)}
    private val displays by lazy { getSystemService(android.hardware.display.DisplayManager::class.java) }
    private var observedOutput=0
    private val settle=Runnable {
        val target=org.retros.console.display.ConsoleDock.target(this)
        if (observedOutput!=target) {
            observedOutput=target
            render()
            val game=android.content.ComponentName(this,org.retros.console.emulation.runtime.NativeGameActivity::class.java)
            val activeGame=getSystemService(android.app.ActivityManager::class.java).appTasks.any { it.taskInfo.topActivity==game }
            if (hasWindowFocus() && !activeGame && !isFinishing) openFrontend()
        }
    }
    private val changes=object: android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(id:Int)=changed()
        override fun onDisplayRemoved(id:Int)=changed()
        override fun onDisplayChanged(id:Int)=changed()
        private fun changed(){ window.decorView.removeCallbacks(settle);window.decorView.postDelayed(settle,350) }
    }
    override fun onStart(){
        super.onStart()
        observedOutput=org.retros.console.display.ConsoleDock.target(this)
        displays.registerDisplayListener(changes,android.os.Handler(android.os.Looper.getMainLooper()))
    }
    override fun onStop(){displays.unregisterDisplayListener(changes);window.decorView.removeCallbacks(settle);super.onStop()}
    private fun preparing(): Boolean= intent.getBooleanExtra("retros.prepare_home",false).also {intent.removeExtra("retros.prepare_home")}
    override fun onCreate(savedInstanceState: Bundle?) {super.onCreate(savedInstanceState);val prepared=preparing();if(savedInstanceState==null && !prepared)openFrontend()}
    override fun onNewIntent(intent: Intent) {super.onNewIntent(intent);setIntent(intent);val prepared=preparing();render();if(!prepared && intent.hasCategory(Intent.CATEGORY_HOME))openFrontend()}
    override fun onResume(){super.onResume();controllerFocus.resume()}
    override fun onPause(){controllerFocus.pause();super.onPause()}
    override fun onWindowFocusChanged(hasFocus: Boolean){super.onWindowFocusChanged(hasFocus);controllerFocus.focus(hasFocus)}
    override fun onUserLeaveHint(){controllerFocus.interaction();super.onUserLeaveHint()}
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {if(event.actionMasked==MotionEvent.ACTION_DOWN)controllerFocus.interaction();return super.dispatchTouchEvent(event)}
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {if(event.action==KeyEvent.ACTION_DOWN)controllerFocus.interaction();return super.dispatchKeyEvent(event)}
    override fun onDestroy(){controllerFocus.destroy();super.onDestroy()}
}
