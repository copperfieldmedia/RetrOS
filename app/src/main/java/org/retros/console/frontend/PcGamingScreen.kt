package org.retros.console.frontend

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.theme.*

@OptIn(ExperimentalLayoutApi::class)
@Composable fun PcGamingScreen(vm: AppViewModel,accounts: ()->Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle();val apps by vm.nativeApps.collectAsStateWithLifecycle();val busy by vm.busy.collectAsStateWithLifecycle()
    val context=LocalContext.current
    val enabled=settings.values["pc_enabled"]=="true"
    var query by remember {mutableStateOf("")}
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=18.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {SettingToggle("Enable PC library","Keep retro emulation independent of optional PC runtimes.",enabled) {vm.option("pc_enabled",it.toString())};Text("Native Android runs an Android application. Local PC translation runs Windows code through a compatibility runtime on this device. Streaming runs the game on another computer; streaming providers are an extension point and are not installed by RetrOS.",color=LocalTokens.current.muted)}}
        if(enabled) {
            item {Panel(Modifier.fillMaxWidth()) {Eyebrow("Steam library");Text("Import the games visible to your own Steam Web API account. Sign-in, Steam Guard, authorised downloads and ownership checks stay inside the external client.",color=LocalTokens.current.muted);FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {ConsoleButton("Configure Steam account",accounts);ConsoleButton("Import Steam library",vm::importSteam,primary=true,enabled=!busy)};Text("Library metadata is not a download entitlement. RetrOS does not include the Steam client or bypass DRM.",color=LocalTokens.current.muted,fontSize=12.sp)}}
            item {Panel(Modifier.fillMaxWidth()) {Eyebrow("Local PC translation");vm.execution.managers.forEach { manager ->
                Text(manager.name,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
                Text(manager.description,color=LocalTokens.current.muted,fontSize=13.sp)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {ConsoleButton("Open ${manager.name}",{vm.action {val result=vm.execution.openManager(context as android.app.Activity,manager.id);if(result is org.retros.console.emulator.LaunchResult.Failure)vm.notify(result.message)}});ConsoleButton("Official website",{runCatching {context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(manager.website)))}.onFailure {vm.notify("No browser available.")}})}
            };Text("Wine, Box64/FEX and DXVK/Proton versions are managed by the runtime. An ARM64 Linux Proton build is not automatically an Android-compatible build.",color=LocalTokens.current.muted,fontSize=12.sp)}}
        }
        item {Panel(Modifier.fillMaxWidth()) {Eyebrow("Native Android");Text("Select an installed app to add it to the same library. This list includes launchable apps so you can choose games that do not declare a game category.",color=LocalTokens.current.muted);ConsoleButton("Find installed apps",vm::listNativeApps);if(apps.isNotEmpty())org.retros.console.theme.ConsoleTextField(query,{query=it},label={Text("Filter Android apps")},singleLine=true,modifier=Modifier.consoleTextNavigation().fillMaxWidth())}}
        items(apps.filter {it.second.contains(query,true)},key={it.first}) {(id,name)->Panel(Modifier.fillMaxWidth()) {Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {Column(Modifier.weight(1f)) {Text(name,fontWeight=FontWeight.SemiBold);Text(id,color=LocalTokens.current.muted,fontSize=12.sp)};ConsoleButton("Add to library",{vm.addNativeApp(id,name)})}}}
    }
}
