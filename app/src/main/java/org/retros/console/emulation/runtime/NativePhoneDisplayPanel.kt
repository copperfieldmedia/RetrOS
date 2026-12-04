@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.emulation.runtime

import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.retros.console.theme.*
import kotlin.coroutines.resume

@Composable internal fun NativePhoneDisplayPanel(token: String) {
    val context=LocalContext.current
    var revision by remember {mutableIntStateOf(0)}
    val status by produceState(Bundle.EMPTY,token,revision) {
        while(true) {
            value=suspendCancellableCoroutine {reply->NativeControlClient.phoneDisplay(context,token){if(reply.isActive)reply.resume(it)}}
            delay(1200)
        }
    }
    fun choose(action: String){NativeControlClient.phoneDisplay(context,token,action){revision++}}
    Eyebrow("Phone screen")
    Text(status.getString("message") ?: "Checking display controls…")
    val connected=status.getBoolean("connected");val controls=status.getBoolean("controls");val bridge=status.getBoolean("bridge")
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        ConsoleButton("Keep phone on",{choose("on")},primary=status.getString("choice")=="on")
        ConsoleButton("Dim phone",{choose("dim")},enabled=connected && controls,primary=status.getString("choice")=="dim")
        ConsoleButton("Turn phone screen off",{choose("off")},enabled=connected && controls && bridge,primary=status.getString("choice")=="off")
    }
    if(!status.getBoolean("armed") && status.getString("choice") in setOf("dim","off"))ConsoleButton("Activate for this connection",{choose("activate")},enabled=connected && controls && (status.getString("choice")!="off" || bridge))
    when {
        !connected->Text("Connect an external display to use phone-screen controls.",color=LocalTokens.current.muted)
        !controls->Text("Optional phone-screen controls need RetrOS controller return enabled in Android Accessibility. The game can keep running on HDMI with the phone on.",color=LocalTokens.current.muted)
        !bridge->Text("Dimming is available. True panel-off needs the optional ADB display helper; stock Android does not expose it to ordinary apps.",color=LocalTokens.current.muted)
    }
    Text("The phone restores when HDMI is disconnected. Reconnect and activate again when ready.",color=LocalTokens.current.muted)
}
