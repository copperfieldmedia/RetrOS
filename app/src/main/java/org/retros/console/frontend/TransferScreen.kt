package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.theme.*

@OptIn(ExperimentalLayoutApi::class)
@Composable fun TransferScreen(vm: AppViewModel,pickFolder: ()->Unit) {
    val transfer by vm.transfer.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val selected=settings.values["transfer_folder"].orEmpty()
    var forget by remember {mutableStateOf(false)}
    PageScrollColumn(verticalArrangement=Arrangement.spacedBy(18.dp)) {
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("1  ·  Choose internal storage")
            Text(settings.folders.find {it.uri==selected}?.name ?: "No receiving folder selected",fontSize=20.sp,fontWeight=FontWeight.SemiBold)
            Text("Create or choose a folder such as Documents / RetrOS on this phone. Files and disc folders keep their names; existing files are never overwritten.",color=LocalTokens.current.muted)
            ConsoleButton("Choose receiving folder",pickFolder,enabled=!transfer.running)
        }
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("2  ·  Connect Windows")
            Text(transfer.message)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                ConsoleButton(if(transfer.running) "Stop receiving" else "Start receiving",{if(transfer.running) vm.stopReceiver() else vm.startReceiver()},primary=!transfer.running,enabled=selected.isNotBlank())
                if(transfer.running) ConsoleButton("New pairing code",{vm.transfer.pairingCode()})
            }
            if(transfer.running) {
                if(transfer.code.isNotBlank()) {Text(transfer.code,fontSize=40.sp,fontWeight=FontWeight.Bold,letterSpacing=8.sp);Text("Pairing code · valid for 5 minutes, 5 attempts",color=LocalTokens.current.muted)}
                Text("Device identity: ${transfer.fingerprint.take(16).uppercase().chunked(4).joinToString(" ")}",fontWeight=FontWeight.Medium)
                Text("Check that this identity matches Windows before entering the code. Afterwards the paired computer reconnects automatically.",color=LocalTokens.current.muted,fontSize=13.sp)
                Text("Manual address: ${transfer.address} · port 43822",color=LocalTokens.current.muted,fontSize=13.sp)
            }
            SettingToggle("Receive when RetrOS opens","Start the receiver automatically while opening this app.",settings.values["transfer_auto"]=="true") {vm.option("transfer_auto",it.toString())}
        }
        if(transfer.total>0) Panel(Modifier.fillMaxWidth()) {LinearProgressIndicator(progress={ (transfer.received.toFloat()/transfer.total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth());Text("${transfer.received/1048576} / ${transfer.total/1048576} MB · ${transfer.completed} files verified")}
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Your files stay local")
            Text("Transfers use encrypted TLS with a pinned device certificate and a private pairing token. The Windows app sends only queued files. Use Add folder for multi-file discs so CUE, BIN, audio tracks and playlists travel together.",color=LocalTokens.current.muted)
            ConsoleButton("Forget paired computer",{forget=true})
        }
    }
    if(forget) ConsoleDialog(onDismissRequest={forget=false},title={Text("Forget the paired computer?")},text={Text("Future transfers will require a new pairing code. Received games are kept.")},confirmButton={ConsoleButton("Forget",{vm.action {vm.transfer.forget()};forget=false})},dismissButton={ConsoleButton("Cancel",{forget=false})})
}
