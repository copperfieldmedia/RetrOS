package org.retros.console.transfer

import android.app.*
import android.content.*
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.retros.console.MainActivity
import org.retros.console.R
import org.retros.console.data.SettingsRepository
import org.retros.console.library.SafScanner

class TransferService: Service(),KoinComponent {
    private val server: TransferServer by inject()
    private val settings: SettingsRepository by inject()
    private val scanner: SafScanner by inject()
    private val monitor: org.retros.console.library.LibraryMonitor by inject()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var scanJob: Job?=null
    override fun onCreate() {
        super.onCreate()
        monitor.companion(true)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("transfers","Windows transfers",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action=="STOP") {stopSelf();return START_NOT_STICKY}
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,1,Intent(this,TransferService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(42,NotificationCompat.Builder(this,"transfers").setSmallIcon(R.drawable.ic_launcher).setContentTitle("RetrOS is ready for Windows transfers").setContentText("Only your paired computer can send files. Tap to open RetrOS.").setContentIntent(open).setOngoing(true).addAction(0,"Stop receiving",stop).build())
        scope.launch {
            val current=settings.settings.first()
            if(!current.values["folder_grant_migration"].isNullOrBlank()){stopSelf();return@launch}
            val destination=current.values["transfer_folder"].orEmpty()
            if(destination.isBlank()) {stopSelf();return@launch}
            server.start(android.net.Uri.parse(destination)) {scope.launch {
                scanJob?.cancel()
                scanJob=scope.launch {delay(2000);while(scanner.progress.value.running)delay(500);scanner.start(scope,settings.settings.first().folders,quick=true)}
            }}
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int,fgsType: Int) {stopSelf()}
    override fun onDestroy() {monitor.companion(false);server.stop();scope.cancel();super.onDestroy()}
    override fun onBind(intent: Intent?): IBinder?=null
}
