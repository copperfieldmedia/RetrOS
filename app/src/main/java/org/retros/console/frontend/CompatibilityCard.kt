package org.retros.console.frontend

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject
import org.retros.console.AppViewModel
import org.retros.console.execution.ExecutionAvailability
import org.retros.console.model.Game
import org.retros.console.theme.*
import java.security.MessageDigest

@Composable fun CompatibilityCard(vm: AppViewModel,game: Game,provider: ExecutionAvailability?) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val fingerprint=listOf(Build.MANUFACTURER,Build.MODEL,Build.VERSION.SDK_INT,Build.SUPPORTED_ABIS.firstOrNull(),provider?.provider?.id,provider?.version).joinToString("|")
    val key="compat_${game.id}_"+MessageDigest.getInstance("SHA-256").digest(fingerprint.toByteArray()).take(12).joinToString("") {"%02x".format(it)}
    val saved=remember(settings.values[key]) {runCatching {JSONObject(settings.values[key].orEmpty())}.getOrNull()}
    var editing by remember {mutableStateOf(false)}
    var outcome by remember(editing,key) {mutableStateOf(saved?.optString("outcome") ?: "Untested")}
    var resolution by remember(editing,key) {mutableStateOf(saved?.optString("resolution") ?: "Runtime default")}
    var runtime by remember(editing,key) {mutableStateOf(saved?.optString("runtime") ?: "")}
    var controls by remember(editing,key) {mutableStateOf(saved?.optString("controller") ?: "Runtime default")}
    var fps by remember(editing,key) {mutableStateOf(saved?.optString("fps") ?: "")}
    var notes by remember(editing,key) {mutableStateOf(saved?.optString("notes") ?: "")}
    Panel(Modifier.fillMaxWidth()) {
        Eyebrow("This device & runtime")
        Text("${Build.MANUFACTURER} ${Build.MODEL} · ${provider?.provider?.name ?: "Choose a provider"} ${provider?.version.orEmpty()}")
        Text(if(saved==null) "Unverified. No performance or compatibility result has been recorded for this device and provider version." else "${saved.optString("outcome")} · user-reported · ${saved.optString("resolution")}${saved.optString("fps").takeIf {it.isNotBlank()}?.let {" · $it FPS"}.orEmpty()}",color=LocalTokens.current.muted,fontSize=13.sp)
        if(saved!=null)Text("Recorded ${saved.optString("observedAt")}\n${saved.optString("runtime")}\n${saved.optString("controller")}\n${saved.optString("notes")}".trim(),color=LocalTokens.current.muted,fontSize=12.sp)
        ConsoleButton("Record compatibility profile",{editing=true},enabled=provider!=null)
        Text("Profiles are observations, not automatic runtime overrides. Configure gameplay controls, resolution and compatibility components in your selected runtime.",color=LocalTokens.current.muted,fontSize=12.sp)
    }
    if(editing) ConsoleDialog(onDismissRequest={editing=false},scrollBody=false,title={Text("Device compatibility profile")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        ChoiceRow("Observed result",listOf("Untested","Starts","Playable","Fails"),outcome) {outcome=it}
        org.retros.console.theme.ConsoleTextField(resolution,{resolution=it.take(80)},label={Text("Resolution / graphics settings")})
        org.retros.console.theme.ConsoleTextField(runtime,{runtime=it.take(240)},label={Text("Wine, translator, graphics versions")})
        org.retros.console.theme.ConsoleTextField(controls,{controls=it.take(240)},label={Text("Controller / runtime profile")})
        org.retros.console.theme.ConsoleTextField(fps,{fps=it.take(8)},label={Text("Measured average FPS (optional)")},isError=fps.isNotBlank() && (fps.toDoubleOrNull()?.let {it.isFinite() && it in 0.0..1000.0}!=true))
        org.retros.console.theme.ConsoleTextField(notes,{notes=it.take(1000)},label={Text("Test method, driver and thermal notes")})
    }},confirmButton={ConsoleButton("Save observation",{
        if(fps.isNotBlank() && fps.toDoubleOrNull()?.let {it.isFinite() && it in 0.0..1000.0}!=true) vm.notify("Enter a measured FPS between 0 and 1000, or leave it empty.")
        else {vm.option(key,JSONObject().put("schema",1).put("gameId",game.id).put("device",Build.MANUFACTURER+" "+Build.MODEL).put("androidApi",Build.VERSION.SDK_INT).put("abi",Build.SUPPORTED_ABIS.firstOrNull().orEmpty()).put("provider",provider?.provider?.id).put("providerVersion",provider?.version).put("outcome",outcome).put("resolution",resolution).put("runtime",runtime).put("controller",controls).put("fps",fps).put("notes",notes).put("provenance","user-reported").put("observedAt",java.time.Instant.now().toString()).toString());editing=false}
    },primary=true)},dismissButton={ConsoleButton("Cancel",{editing=false})})
}
