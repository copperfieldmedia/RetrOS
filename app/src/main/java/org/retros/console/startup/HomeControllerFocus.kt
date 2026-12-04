package org.retros.console.startup

import android.app.KeyguardManager
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import org.retros.console.emulation.runtime.NativeControlClient

/** Only reports this window. A touch, key press or deliberate leave cancels automatic recovery. */
internal class HomeControllerFocus(private val activity: HomeEntryActivity) {
    private val handler=Handler(Looper.getMainLooper())
    private val lifetime=Binder()
    private var resumed=false
    private var focusedAt=0L
    private var interacted=false
    private var destroyed=false
    private var lastReported: Boolean?=null
    private val heartbeat=object: Runnable {override fun run(){report();if(!destroyed && resumed && activity.hasWindowFocus() && !interacted)handler.postDelayed(this,400)}}
    fun resume(){resumed=true;refresh()}
    fun pause(){resumed=false;refresh()}
    fun focus(value: Boolean){if(value){focusedAt=SystemClock.uptimeMillis();interacted=false};refresh()}
    fun interaction(){interacted=true;refresh()}
    fun destroy(){destroyed=true;resumed=false;refresh()}
    private fun refresh(){handler.removeCallbacks(heartbeat);heartbeat.run()}
    private fun report() {
        val eligible=!destroyed && resumed && !interacted && activity.hasWindowFocus() &&
            activity.window.decorView.display?.displayId==Display.DEFAULT_DISPLAY &&
            !activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked && ConsoleLauncher.isDefault(activity)
        if(lastReported!=eligible){android.util.Log.i("RetrOSDisplay","Own Home focus eligible=$eligible");lastReported=eligible}
        NativeControlClient.homeFocus(activity.applicationContext,eligible,focusedAt,lifetime)
    }
}
