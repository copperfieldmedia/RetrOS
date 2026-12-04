package org.retros.console.startup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object StartupNotification {
    const val CHANNEL="console_startup"
    const val ID=83
    fun enabled(context: Context)=context.getSharedPreferences("console-startup",Context.MODE_PRIVATE).getBoolean("notify",false)
    fun setEnabled(context: Context,enabled: Boolean) {
        context.getSharedPreferences("console-startup",Context.MODE_PRIVATE).edit().putBoolean("notify",enabled).apply()
        if(!enabled)context.getSystemService(NotificationManager::class.java).cancel(ID)
    }
    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Console startup",NotificationManager.IMPORTANCE_LOW))
    }
    fun available(context: Context): Boolean = runCatching {
        createChannel(context)
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    }.getOrDefault(false)
    internal fun eligible(action: String?,unlocked: Boolean,optedIn: Boolean)=
        unlocked && optedIn && action in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED)
    fun post(context: Context) {
        if(!available(context))return
        val open=PendingIntent.getActivity(context,ID,Intent(context,org.retros.console.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val recover=PendingIntent.getActivity(context,ID+1,ConsoleLauncher.recoveryIntent(context),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=NotificationCompat.Builder(context,CHANNEL).setSmallIcon(org.retros.console.R.drawable.ic_launcher)
            .setContentTitle("RetrOS is available").setContentText("Open your console, or use recovery if setup needs attention.")
            .setContentIntent(open).addAction(0,"Recovery",recover).setAutoCancel(true).setOnlyAlertOnce(true).build()
        // Permission/channel settings can change between the check and posting.
        runCatching {context.getSystemService(NotificationManager::class.java).notify(ID,notification)}
    }
}

/** No activity launch, scraping, emulator launch or dataSync foreground service at boot. */
class StartupReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        if(StartupNotification.eligible(intent.action,context.getSystemService(UserManager::class.java).isUserUnlocked,StartupNotification.enabled(context)))
            StartupNotification.post(context)
    }
}
