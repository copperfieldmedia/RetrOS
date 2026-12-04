package org.retros.console.online

import android.app.*
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.retros.console.MainActivity
import org.retros.console.R

class ArtworkService: Service(),KoinComponent {
    private val batch: BatchArtwork by inject()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var running: Job?=null
    private var observer: Job?=null
    private var latestStartId=0
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("artwork","Artwork scraping",NotificationManager.IMPORTANCE_LOW))
    }
    private fun notification(): Notification {
        val state=batch.progress.value
        val open=PendingIntent.getActivity(this,51,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val pause=PendingIntent.getService(this,52,Intent(this,ArtworkService::class.java).setAction("PAUSE").setData(android.net.Uri.parse("retros://artwork/${state.id}")).putExtra("batch",state.id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this,"artwork").setSmallIcon(R.drawable.ic_launcher).setContentTitle("Scraping artwork · ${state.done}/${state.items.size}")
            .setContentText(state.message).setContentIntent(open).setOngoing(true).setProgress(state.items.size,state.done,false).addAction(0,"Pause",pause).build()
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        latestStartId=startId
        if(intent?.action=="PAUSE") {if(intent.getStringExtra("batch")==batch.progress.value.id) {scope.launch {batch.pause()}};if(running?.isCompleted!=false)stopSelfResult(startId);return START_NOT_STICKY}
        startForeground(51,notification())
        if(running?.isCompleted==false)return START_NOT_STICKY
        observer?.cancel();observer=scope.launch {batch.progress.collectLatest {getSystemService(NotificationManager::class.java).notify(51,notification())}}
        val current=batch.start(scope)
        running=current
        val currentObserver=observer
        current.invokeOnCompletion {currentObserver?.cancel();scope.launch(Dispatchers.Main.immediate) {if(running===current)stopSelfResult(latestStartId)}}
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int,fgsType: Int) {scope.cancel();stopSelf()}
    override fun onDestroy() {scope.cancel();super.onDestroy()}
    override fun onBind(intent: Intent?): IBinder?=null
}
