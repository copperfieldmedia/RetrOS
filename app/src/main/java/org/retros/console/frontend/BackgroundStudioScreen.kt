@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.retros.console.AppViewModel
import org.retros.console.theme.*

@Composable fun BackgroundStudioScreen(vm: AppViewModel,spec: ThemeSpec) {
    var draft by remember {mutableStateOf(spec)}
    val latest by rememberUpdatedState(draft)
    LaunchedEffect(draft){delay(220);if(draft!=spec)vm.theme(draft)}
    DisposableEffect(Unit){onDispose {if(latest!=spec)vm.theme(latest)}}
    val s=draft.studio
    fun change(value: StudioSpec){draft=draft.copy(background="studio",studio=value)}
    var tab by rememberSaveable {mutableStateOf("Presets")}
    var query by rememberSaveable {mutableStateOf("")}
    var category by rememberSaveable {mutableStateOf("All")}
    val context=LocalContext.current
    val lowMemory=remember{context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice}
    val studioGames by vm.games.collectAsState()
    val currentGame=remember(studioGames) {studioGames.maxByOrNull {it.lastPlayed}}
    val scene=StudioContext(currentGame?.systemId.orEmpty(),currentGame?.title.orEmpty())
    val selected=remember(s,scene){StudioIcons.resolve(s,scene).toSet()}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->if(uri!=null)vm.action {
        val bytes=JSONObject().put("format","retros-background-studio").put("version",1).put("config",latest.studio.json()).toString(2).toByteArray()
        withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri,"wt")?.use {it.write(bytes)} ?: error("Destination unavailable")};vm.notify("Background settings exported.")
    }}
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)vm.action {
        val value=withContext(Dispatchers.IO) {
            val bytes=context.contentResolver.openInputStream(uri)?.use {org.retros.console.emulation.runtime.NativeContent.readBounded(it,32768)} ?: error("File unavailable")
            val j=JSONObject(String(bytes,Charsets.UTF_8));require(!j.has("version") || j.getInt("version")==1) {"Unsupported background version."}
            StudioSpec.parse(j.optJSONObject("config") ?: j.optJSONObject("studio") ?: j)
        };change(value);vm.notify("Background settings imported.")
    }}
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=20.dp)) {
        item(key="preview") {
            Box(Modifier.fillMaxWidth().height(220.dp)) {
                CompositionLocalProvider(LocalThemeSpec provides draft.copy(background="studio")){AmbientBackground(studioContext=scene)}
                Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("RetrOS",fontSize=30.sp)
                    Text("${selected.size} packs · ${StudioIcons.all.count {it.pack in selected}} unique icons",color=LocalTokens.current.muted)
                    Text("${s.count(lowMemory)} visible · ${s.fps(lowMemory)} FPS limit",color=LocalTokens.current.muted)
                    ConsoleButton(if(draft.background=="studio")"Background active" else "Use this background",{draft=draft.copy(background="studio")},primary=draft.background=="studio")
                }
            }
        }
        item(key="tabs"){ChoiceRow("",listOf("Presets","Packs","Appearance","Motion","Comfort"),tab){tab=it}}
        when(tab) {
            "Presets"->{
                items(StudioIcons.presets,key={it.id}) {preset->ConsoleButton(preset.name,{change(preset.spec)},Modifier.fillMaxWidth(),primary=s==preset.spec)}
                item {FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    ConsoleButton("Import settings",{import.launch(arrayOf("application/json","text/plain"))})
                    ConsoleButton("Export settings",{export.launch("RetrOS-background.json")})
                }}
            }
            "Packs"->{
                item {Panel(Modifier.fillMaxWidth()) {
                    ChoiceRow("Selection",listOf("My packs","Follow system","Follow game"),when(s.selectionMode){"system"->"Follow system";"game"->"Follow game";else->"My packs"}) {change(s.copy(selectionMode=when(it){"Follow system"->"system";"Follow game"->"game";else->"manual"}))}
                    if(s.selectionMode!="manual") {
                        Text("${scene.game.ifBlank {"Current system"}} · ${selected.joinToString()}",color=LocalTokens.current.muted)
                        ConsoleButton("Keep this mix",{change(s.copy(selectionMode="manual",selectedPacks=selected.toList()))})
                    }
                    org.retros.console.theme.ConsoleTextField(query,{query=it.take(100)},label={Text("Search packs")},singleLine=true,modifier=Modifier.fillMaxWidth().consoleTextNavigation())
                    ChoiceRow("Collection",listOf("All")+StudioIcons.all.map {it.category}.distinct(),category){category=it}
                    if(s.selectionMode=="manual")ConsoleButton("Clear selection",{change(s.copy(selectedPacks=emptyList(),mainPack=""))})
                }}
                items(StudioIcons.packs.filter {pack->pack.contains(query,true) && (category=="All" || StudioIcons.all.any {it.pack==pack && it.category==category})},key={it}) {pack->
                    val icons=remember(pack){StudioIcons.all.filter {it.pack==pack}}
                    Panel(Modifier.fillMaxWidth()) {
                        SettingToggle("$pack · ${icons.size}",icons.take(3).joinToString {it.name},pack in selected) {checked->
                            change(s.copy(selectionMode="manual",selectedPacks=if(checked)(selected+pack).toList() else (selected-pack).toList()))
                        }
                        if(pack in selected)ConsoleButton(if(s.mainPack==pack)"Primary pack" else "Make primary",{change(s.copy(mainPack=pack))},primary=s.mainPack==pack)
                    }
                }
                item {SettingSlider("Primary pack weighting",s.mainWeight,1f..10f,{change(s.copy(mainWeight=it))},"${s.mainWeight.toInt()}×",1f)}
            }
            "Appearance"->item {Panel(Modifier.fillMaxWidth()) {
                SettingToggle("Icons","Draw the selected icon pool.",s.enabled){change(s.copy(enabled=it))}
                ChoiceRow("Colours",listOf("Theme","Classic","Custom","Cycle"),s.colourMode.replaceFirstChar {it.uppercase()}){change(s.copy(colourMode=it.lowercase()))}
                if(s.colourMode=="custom")StudioColours(s.palette){change(s.copy(palette=it))}
                StudioColours(listOf(s.backgroundColor),"Background colour"){change(s.copy(backgroundColor=it.first()))}
                SettingSlider("Density",s.density.toFloat(),0f..64f,{change(s.copy(density=it.toInt()))},"${s.count(lowMemory)} visible / ${s.density} requested",1f)
                SettingSlider("Smallest icon",s.sizeMin,16f..220f,{change(s.copy(sizeMin=it,sizeMax=maxOf(it,s.sizeMax)))},"${s.sizeMin.toInt()}",2f)
                SettingSlider("Largest icon",s.sizeMax,16f..220f,{change(s.copy(sizeMax=it,sizeMin=minOf(it,s.sizeMin)))},"${s.sizeMax.toInt()}",2f)
                SettingSlider("Visibility",s.opacity,0f..1f,{change(s.copy(opacity=it))})
                SettingSlider("Glow",s.glow,0f..35f,{change(s.copy(glow=it))},"${s.glow.toInt()}",1f)
                SettingSlider("Depth",s.depth,0f..1f,{change(s.copy(depth=it))})
                SettingToggle("Ambient gradient","A subtle wash of your theme colour.",s.gradientEnabled){change(s.copy(gradientEnabled=it))}
            }}
            "Motion"->item {Panel(Modifier.fillMaxWidth()) {
                ChoiceRow("Movement",StudioSpec.motions.map {it.replaceFirstChar(Char::uppercase)},s.pattern.replaceFirstChar(Char::uppercase)){change(s.copy(pattern=it.lowercase()))}
                SettingSlider("Speed",s.speed,0f..3f,{change(s.copy(speed=it))},"%.2f×".format(s.speed),.05f)
                SettingSlider("Tilt",s.tilt,0f..45f,{change(s.copy(tilt=it))},"${s.tilt.toInt()}°",1f)
                SettingToggle("Full rotation","Spin continuously instead of gentle tilting.",s.fullRotation){change(s.copy(fullRotation=it))}
                if(s.fullRotation)SettingSlider("Spin speed",s.spinSpeed,0f..30f,{change(s.copy(spinSpeed=it))},"${s.spinSpeed.toInt()}°/s",1f)
                ConsoleButton("Shuffle positions",{change(s.copy(seed=(s.seed+104729)%4294967296L))})
            }}
            "Comfort"->item {Panel(Modifier.fillMaxWidth()) {
                ChoiceRow("Quality",listOf("Battery","Balanced","High"),s.quality.replaceFirstChar(Char::uppercase)){change(s.copy(quality=it.lowercase()))}
                Text("Battery: 12 icons / 15 FPS. Balanced: 32 / 30. High: 48 / 60. Low-memory devices use Battery limits. These are limits, not measured performance.",color=LocalTokens.current.muted)
                SettingToggle("Reduce motion","Freeze background animation.",draft.reducedMotion){draft=draft.copy(reducedMotion=it)}
                SettingToggle("Protect content","Fade icons near the centre to keep text readable.",s.avoidContent){change(s.copy(avoidContent=it))}
                SettingSlider("Content fade",s.contentFade,0f..1f,{change(s.copy(contentFade=it))})
                SettingSlider("Prefer edges",s.edgeBias,0f..1f,{change(s.copy(edgeBias=it))})
                SettingSlider("Vignette",s.vignette,0f..1f,{change(s.copy(vignette=it))})
                Text("Animation stops when RetrOS is hidden and honours Android's reduced-motion setting. Only visible icons are cached. Your companion inherits the same settings.",color=LocalTokens.current.muted)
            }}
        }
    }
}

@Composable private fun StudioColours(colours: List<String>,label: String="Palette",change: (List<String>)->Unit) {
    var draft by remember(colours){mutableStateOf(colours)}
    var error by remember{mutableStateOf(false)}
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {draft.forEachIndexed {index,colour->org.retros.console.theme.ConsoleTextField(colour,{value->draft=draft.toMutableList().also {it[index]=value.take(7)};error=false},label={Text(if(draft.size==1)label else "$label ${index+1}")},singleLine=true,isError=error,modifier=Modifier.weight(1f).consoleTextNavigation())}}
    ConsoleButton("Apply $label",{if(draft.all {it.matches(Regex("#[0-9a-fA-F]{6}"))})change(draft.map {it.uppercase()}) else error=true})
    if(error)Text("Use # followed by six hexadecimal digits.",color=LocalTokens.current.error)
}
