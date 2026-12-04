@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.retros.console.emulation.shaders.*
import org.retros.console.theme.*
import java.text.DecimalFormat

@Composable internal fun ShaderSettingsPanel(
    selection: ShaderSelection, onChange: (ShaderSelection) -> Unit, onInherit: () -> Unit,
    enabled: Boolean = true, runtimeMessage: String = "", inheritLabel: String = "Use inherited preset"
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var generation by remember { mutableIntStateOf(0) }
    var inventory by remember { mutableStateOf<ShaderInventory?>(null) }
    var details by remember(selection.id) { mutableStateOf<ShaderPreset?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var catalogue by rememberSaveable { mutableStateOf(false) }
    val format = remember { DecimalFormat("0.###") }
    LaunchedEffect(generation) {
        try { inventory = withContext(Dispatchers.IO) { ShaderLibrary.inventory(context) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = e.localizedMessage ?: "Could not read installed shaders." }
    }
    LaunchedEffect(selection.id,generation) {
        details = null
        if (selection.id != "off") {
            try { details = withContext(Dispatchers.IO) { ShaderLibrary.load(context,selection.id) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = e.localizedMessage ?: "Could not open this preset." }
        }
    }
    fun install(action: () -> String) {
        if (busy) return
        busy = true
        status = "Installing…"
        scope.launch {
            try { status = withContext(Dispatchers.IO) { action() }; generation++ }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = e.localizedMessage ?: "Could not install the preset." }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) install {
            val entries = ShaderLibrary.importZip(context,uri)
            if (entries.size == 1) "Installed ${entries.first().title}." else "Installed ${entries.size} presets."
        }
    }
    val entries = inventory?.installed.orEmpty()
    val active = entries.find { it.id == selection.id }
    Panel(Modifier.fillMaxWidth()) {
        Eyebrow("Video shaders")
        Text("Filters the game picture. Menus and controls stay clear.",color=LocalTokens.current.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ConsoleButton("Preset · "+(active?.title ?: if(selection.id=="off")"Off" else selection.id),{choosing=true},primary=true,enabled=enabled && inventory!=null)
            ConsoleButton(inheritLabel,onInherit,enabled=enabled)
            ConsoleButton("Download shaders",{catalogue=!catalogue},primary=catalogue,enabled=inventory!=null)
            ConsoleButton("Import shader ZIP",{picker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))},enabled=!busy)
        }
        if(!enabled) Text("Stop video recording to change the active preset.",color=LocalTokens.current.muted)
        if(runtimeMessage.isNotBlank()) Text(runtimeMessage,color=LocalTokens.current.error)
        if(status.isNotBlank()) Text(status,color=LocalTokens.current.secondaryText)
        if(catalogue) {
            val list=inventory?.available.orEmpty()
            if(list.isEmpty()) Text("All catalogue presets are installed.",color=LocalTokens.current.muted)
            for(item in list) {
                Text(item.detail,color=LocalTokens.current.muted)
                ConsoleButton("Download ${item.title}",{install { "Installed ${ShaderLibrary.download(context,item).title}." }},enabled=!busy)
            }
            Text("To import a preset, zip its .slangp or .glslp file with its sources and textures in their original folders.",color=LocalTokens.current.muted)
        }
    }
    details?.let { preset ->
        Panel(Modifier.fillMaxWidth()) {
            Eyebrow(active?.title ?: "Preset settings")
            val formatName = if(preset.isSlang) "Slang" else "GLSL"
            Text("$formatName · "+if(preset.passes.size==1)"1 pass" else "${preset.passes.size} passes",color=LocalTokens.current.muted)
            for(parameter in preset.parameters) {
                val value=parameter.clamp(selection.parameters[parameter.key] ?: parameter.initial)
                if(enabled) SettingSlider(parameter.label,value,parameter.min..parameter.max,{ raw ->
                    val next=parameter.clamp(raw)
                    val values=if(next==parameter.initial)selection.parameters-parameter.key else selection.parameters+(parameter.key to next)
                    onChange(ShaderSelection(selection.id,values))
                },format.format(value),parameter.step)
                else Text("${parameter.label} · ${format.format(value)}")
            }
            if(preset.parameters.isEmpty())Text("This preset has no adjustable parameters.",color=LocalTokens.current.muted)
            if(selection.parameters.isNotEmpty())ConsoleButton("Restore preset defaults",{onChange(ShaderSelection(selection.id))},enabled=enabled)
        }
    }
    if(choosing) SelectionDialog("Video preset",listOf("off" to "Off")+entries.map {it.id to it.title},selection.id,
        { id -> if(id != selection.id)onChange(ShaderSelection(id));status="";choosing=false },{choosing=false})
}
