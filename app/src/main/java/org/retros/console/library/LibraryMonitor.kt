package org.retros.console.library

import android.content.*
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.retros.console.data.SettingsRepository

/** Observe granted sources only; never scan unselected drives or wake a sleeping phone. */
class LibraryMonitor(private val context: Context,private val settings: SettingsRepository,private val scanner: SafScanner) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var foreground=false
    private var companion=false
    private var pending: Job?=null
    private var poll: Job?=null
    private var observer: ContentObserver?=null
    private val receiver=object: BroadcastReceiver(){override fun onReceive(c: Context?,intent: Intent?){request()}}
    init {
        val filter=IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED);addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED);addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);addDataScheme("file")
        }
        ContextCompat.registerReceiver(context,receiver,filter,ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {settings.settings.map {it.folders}.distinctUntilChanged().collect {folders ->
            observer?.let {context.contentResolver.unregisterContentObserver(it)}
            observer=object: ContentObserver(Handler(Looper.getMainLooper())) {override fun onChange(selfChange: Boolean){request()}}
            for(folder in folders)runCatching {context.contentResolver.registerContentObserver(Uri.parse(folder.uri),true,observer!!)}
            request()
        }}
    }
    fun foreground(value: Boolean){foreground=value;activeChanged()}
    fun companion(value: Boolean){companion=value;activeChanged()}
    private fun activeChanged() {
        if(foreground || companion) {
            if(poll?.isActive!=true)poll=scope.launch {
                request()
                while(isActive){
                    delay(30_000)
                    // Notifications queue genuine changes. A periodic fallback must not queue
                    // another full directory walk behind an already-running scan.
                    if(!scanner.progress.value.running)request()
                }
            }
        } else {poll?.cancel();poll=null;pending?.cancel();pending=null}
    }
    fun request() {
        if(!foreground && !companion)return
        if(pending?.isActive==true)return
        pending=scope.launch {
            delay(900)
            while(isActive) {
                val current=settings.settings.first()
                if(current.values["folder_grant_migration"].isNullOrBlank() && scanner.start(scope,current.folders,quick=true))break
                delay(500)
            }
        }
    }
}
