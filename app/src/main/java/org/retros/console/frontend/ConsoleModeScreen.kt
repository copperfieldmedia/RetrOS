@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.retros.console.input.ReturnSession
import org.retros.console.startup.ConsoleLauncher
import org.retros.console.startup.StartupNotification
import org.retros.console.theme.*

internal fun returnServiceStatus(enabled: Boolean,connected: Boolean,waiting: Boolean)=when {
    connected -> "Connected"
    !enabled -> "Off"
    waiting -> "Connecting…"
    else -> "Enabled, but not connected — reopen Accessibility settings"
}

@Composable fun ConsoleModeScreen() {
    val context=LocalContext.current
    val activity=context as? Activity
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val connected by ReturnSession.connected.collectAsStateWithLifecycle()
    val manager=remember {org.retros.console.display.ExternalDisplayManager.from(context)}
    val displays=manager?.state?.collectAsStateWithLifecycle()?.value
    var home by remember {mutableStateOf(ConsoleLauncher.defaultStatus(context))}
    var notifications by remember {mutableStateOf(StartupNotification.enabled(context))}
    var canNotify by remember {mutableStateOf(StartupNotification.available(context))}
    var serviceEnabled by remember {mutableStateOf(false)}
    var waiting by remember {mutableStateOf(true)}
    var message by remember {mutableStateOf("")}
    fun refresh() {
        home=ConsoleLauncher.defaultStatus(context);canNotify=StartupNotification.available(context)
        val service=ComponentName(context,org.retros.console.input.ReturnToFrontendService::class.java)
        serviceEnabled=runCatching {Settings.Secure.getString(context.contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.mapNotNull(ComponentName::unflattenFromString)?.contains(service)==true
        }.getOrDefault(false)
    }
    val homePicker=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {refresh()}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {refresh()}
    LaunchedEffect(lifecycle) {if(lifecycle==Lifecycle.State.RESUMED){refresh();waiting=true;delay(4000);waiting=false;while(true){refresh();delay(1500)}}}
    fun open(intent: Intent) {if(activity==null || !ConsoleLauncher.leave(activity,intent))message="Android could not open that screen."}
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=18.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Default launcher")
            Text(when(home){true -> "RetrOS is your Home app";false -> "RetrOS is not your Home app";null -> "Home status unavailable"})
            Text("Choose RetrOS to open your console with Home and after unlocking at startup. Android may still show its lock screen.",color=LocalTokens.current.muted)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton(if(home==true)"Change default Home" else "Use RetrOS as Home",{
                    (activity as? org.retros.console.MainActivity)?.controllerFocus?.userLeave()
                    manager?.restorePhone()
                    runCatching {
                        val request=ConsoleLauncher.requestIntent(context)
                        if(request.action==Settings.ACTION_HOME_SETTINGS)open(request) else homePicker.launch(request)
                    }.onFailure {open(Intent(Settings.ACTION_HOME_SETTINGS))}
                },primary=home!=true)
                ConsoleButton("Android settings",{open(Intent(Settings.ACTION_SETTINGS))})
            }
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Startup")
            SettingToggle("Startup notification","A shortcut after restart or app update, once the phone is unlocked.",notifications) {
                notifications=it;StartupNotification.setEnabled(context,it)
                if(it && Build.VERSION.SDK_INT>=33 && !canNotify)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            if(notifications && !canNotify) {
                Text("Notifications are blocked. Home and recovery inside RetrOS still work.",color=LocalTokens.current.muted)
                ConsoleButton("Notification settings",{open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID,StartupNotification.CHANNEL))})
            }
            Text("Games never start automatically. Optional display helpers may need reconnecting after a reboot; the phone screen stays on until you activate screen-off again.",color=LocalTokens.current.muted)
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Startup checks")
            Text("Controller return: ${returnServiceStatus(serviceEnabled,connected,waiting)}")
            Text("Phone screen-off helper: ${if(displays?.bridgeReady==true)"Ready" else "Unavailable (optional)"}")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton("Accessibility settings",{open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))})
                ConsoleButton("Turn phone screen on",{manager?.restorePhone();message="Phone screen-on requested."})
            }
        }}
        item {Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Recovery & exit")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ConsoleButton("Open recovery",{activity?.let {ConsoleLauncher.recovery(it)}})
                ConsoleLauncher.alternatives(context).forEach {(component,label) ->
                    ConsoleButton("Open $label",{open(ConsoleLauncher.alternateIntent(component,context.packageName))})
                }
            }
            Text("Recovery keeps your library, saves, accounts and display preferences. Opening another launcher does not change the default Home app.",color=LocalTokens.current.muted)
        }}
        if(message.isNotBlank())item {Text(message)}
    }
}
