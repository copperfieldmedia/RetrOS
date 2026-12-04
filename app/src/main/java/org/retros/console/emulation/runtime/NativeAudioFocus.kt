package org.retros.console.emulation.runtime

import android.content.*
import android.media.*
import android.os.*
import androidx.core.content.ContextCompat

/** Stock Android focus/noisy-route handling; interruption always requires an explicit Resume. */
internal class NativeAudioFocus(context: Context,private val interrupted: ()->Unit) {
    private val context=context.applicationContext
    private val manager=context.getSystemService(AudioManager::class.java)
    private var held=false
    private var registered=false
    private val request=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({change->if(change!=AudioManager.AUDIOFOCUS_GAIN){held=false;interrupted()}},Handler(Looper.getMainLooper())).build()
    private val noisy=object: BroadcastReceiver(){override fun onReceive(c: Context?,i: Intent?){if(i?.action==AudioManager.ACTION_AUDIO_BECOMING_NOISY)interrupted()}}
    fun acquire(): Boolean {
        if(!registered){ContextCompat.registerReceiver(context,noisy,IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),ContextCompat.RECEIVER_NOT_EXPORTED);registered=true}
        if(!held)held=manager.requestAudioFocus(request)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return held
    }
    fun release(){manager.abandonAudioFocusRequest(request);held=false}
    fun close(){release();if(registered){context.unregisterReceiver(noisy);registered=false}}
}
