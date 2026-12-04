@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.retros.console.AppViewModel
import org.retros.console.data.Settings
import org.retros.console.model.*
import org.retros.console.theme.*
import kotlin.math.roundToInt

@Composable fun SettingsScreen(open: (String)->Unit) {
    val entries=listOf("Help" to "Search the user guide or replay first-time setup","Console mode" to "Default Home, startup checks and recovery","Appearance" to "Colours, ambient backgrounds, presets and accessibility","Background Studio" to "Icon packs, presets, motion and performance","Display" to "Screen output, orientation, margins and brightness","Folders" to "Game folders, scanning and storage permissions","Transfers" to "Receive games from your Windows PC over Wi-Fi","Emulation" to "Built-in cores, compatibility, firmware and core options","Accounts" to "Artwork services and RetroAchievements","Batch artwork" to "Scrape a system, resume progress and review matches","Backups" to "Scraped media and native save states","Pause controls" to "Emulator pause menus and controller shortcuts","PC & Android games" to "Optional Steam library, local runtimes and native Android games","Controllers" to "Button mapping, return shortcut and input test","Diagnostics" to "Device capabilities and compatibility export","About" to "Privacy, licences and project information")
    val icons=listOf(Icons.Outlined.MenuBook,Icons.Outlined.Home,Icons.Outlined.Palette,Icons.Outlined.Animation,Icons.Outlined.Tv,Icons.Outlined.Folder,Icons.Outlined.SwapHoriz,Icons.Outlined.Memory,Icons.Outlined.AccountCircle,Icons.Outlined.ImageSearch,Icons.Outlined.Backup,Icons.Outlined.PauseCircleOutline,Icons.Outlined.Computer,Icons.Outlined.SportsEsports,Icons.Outlined.Tune,Icons.Outlined.Info)
    val cards=remember {entries.zip(icons)}
    AdaptiveCardRows(cards,220.dp,9.dp,keyOf={it.first.first}) { (entry,icon)->
        val (title,detail)=entry
        SettingTile(title,detail,icon){open(title)}
    }
}
fun Modifier.semanticsLabel(text: String)=this.then(Modifier.semantics { contentDescription=text })

@Composable fun AppearanceScreen(vm: AppViewModel,spec: ThemeSpec,onImport: ()->Unit,onExport: ()->Unit) {
    var hex by remember(spec.accent) { mutableStateOf(spec.accent) }; var secondary by remember(spec.secondary) { mutableStateOf(spec.secondary) }
    var hexError by remember { mutableStateOf(false) }
    var presetName by rememberSaveable { mutableStateOf("My theme") }
    val settings by vm.settings.collectAsStateWithLifecycle()
    var recent by rememberSaveable { mutableStateOf(listOf("#4DE4FF","#B69AFF","#FFBF86","#97E6B1","#FFFFFF")) }
    fun applyAccent(value: String) { vm.theme(spec.copy(accent=value,name="Custom")); recent=(listOf(value)+recent).distinct().take(8) }
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(18.dp),contentPadding=PaddingValues(bottom=18.dp)) {
        item { Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Theme presets")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { ThemeSpec.presets.forEach { preset -> ConsoleButton(preset.name,{vm.theme(preset)},primary=spec.name==preset.name) } }
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) { org.retros.console.theme.ConsoleTextField(presetName,{presetName=it.take(40)},label={Text("Preset name")},singleLine=true,modifier=Modifier.consoleTextNavigation().weight(1f)); ConsoleButton("Save preset",{vm.option("preset_"+presetName,spec.copy(name=presetName).json())}) }
            settings.values.filterKeys { it.startsWith("preset_") }.forEach { (key,value)-> ConsoleButton(key.removePrefix("preset_"),{runCatching { ThemeSpec.parse(value) }.onSuccess(vm::theme)}) }
        } }
        item { Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Main colour")
            Text("Panels, buttons and borders follow this colour. Highlight controls the background accent. RGB sliders also support left/right keys.",color=LocalTokens.current.muted,fontSize=13.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) { recent.forEach { colour->ConsoleButton(colour,{applyAccent(colour)},primary=colour==spec.accent,swatch=hexColor(colour)) } }
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) { org.retros.console.theme.ConsoleTextField(hex,{hex=it;hexError=false},label={Text("Main colour hex")},singleLine=true,isError=hexError,modifier=Modifier.consoleTextNavigation().weight(1f)); org.retros.console.theme.ConsoleTextField(secondary,{secondary=it;hexError=false},label={Text("Highlight hex")},singleLine=true,isError=hexError,modifier=Modifier.consoleTextNavigation().weight(1f)) }
            ConsoleButton("Apply colours",{if(Regex("#[0-9a-fA-F]{6}").matches(hex) && Regex("#[0-9a-fA-F]{6}").matches(secondary)) {vm.theme(spec.copy(accent=hex.uppercase(),secondary=secondary.uppercase(),name="Custom"));recent=(listOf(hex.uppercase())+recent).distinct().take(8)} else hexError=true})
            if(hexError) Text("Use # followed by six hexadecimal digits, for example #4DE4FF.",color=LocalTokens.current.error)
            val c=hexColor(spec.accent)
            listOf("Red" to c.red,"Green" to c.green,"Blue" to c.blue).forEachIndexed { channel,(label,value) -> SettingSlider(label,value,0f..1f,{v -> val rgb=listOf(if(channel==0) v else c.red,if(channel==1) v else c.green,if(channel==2) v else c.blue).map { (it*255).roundToInt().coerceIn(0,255) };vm.theme(spec.copy(accent="#%02X%02X%02X".format(rgb[0],rgb[1],rgb[2]),name="Custom"))},(value*255).roundToInt().toString(),increment=1f/255f) }
        } }
        item { Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Ambient background")
            val backgrounds=ThemeSpec.backgrounds.associateWith {if(it=="studio")"Background Studio" else if(it=="gaming")"Gaming symbols" else it.replaceFirstChar {c->c.uppercase()}}
            ChoiceRow("Background",backgrounds.values.toList(),backgrounds.getValue(spec.background)) {label -> vm.theme(spec.copy(background=backgrounds.entries.first {it.value==label}.key)) }
            Box(Modifier.fillMaxWidth().height(220.dp)) { AmbientBackground(); Text("Background preview",color=LocalTokens.current.text,modifier=Modifier.padding(22.dp)) }
            SettingSlider("Intensity",spec.intensity,0f..1f,{vm.theme(spec.copy(intensity=it))})
            SettingSlider("Motion speed",spec.speed,0f..1f,{vm.theme(spec.copy(speed=it))})
            if(spec.background=="gaming") GamingBackgroundControls(spec,vm::theme)
            SettingSlider("Panel opacity",spec.opacity,.5f..1f,{vm.theme(spec.copy(opacity=it))})
            SettingSlider("Corner softness",spec.radius.toFloat(),0f..28f,{vm.theme(spec.copy(radius=it.toInt()))},"${spec.radius} dp",increment=1f)
            Text("Decorative backgrounds pause during scrolling. Interface motion follows the display refresh rate.",color=LocalTokens.current.muted,fontSize=12.sp)
        } }
        item { Panel(Modifier.fillMaxWidth()) {
            Eyebrow("Comfort & accessibility")
            SettingSlider("Animation intensity",spec.motionIntensity,0f..1f,{vm.theme(spec.copy(motionIntensity=it))},increment=.05f)
            SettingToggle("Artwork lighting","Tint the library from the selected cover or system colour. Show saved fan art on game pages.",spec.artworkScenes){vm.theme(spec.copy(artworkScenes=it))}
            SettingToggle("Navigation sounds","Soft sounds for focus and selection.",spec.navigationSounds){vm.theme(spec.copy(navigationSounds=it))}
            SettingToggle("Reduce motion","Keep artwork, focus and menus still.",spec.reducedMotion) { vm.theme(spec.copy(reducedMotion=it)) }
            SettingToggle("High contrast","Brighter secondary text and panel borders.",spec.highContrast) { vm.theme(spec.copy(highContrast=it)) }
            SettingToggle("Low-power mode","Use a still background to reduce graphics work.",spec.lowPower) { vm.theme(spec.copy(lowPower=it)) }
            SettingSlider("Text size",spec.textScale,.85f..1.4f,{vm.theme(spec.copy(textScale=it))})
        } }
        item { FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { ConsoleButton("Import theme",onImport);ConsoleButton("Export theme",onExport);ConsoleButton("Reset to Arctic",{vm.theme(ThemeSpec())}) } }
    }
}

@Composable fun FoldersScreen(vm: AppViewModel,settings: Settings,pick: ()->Unit,prepare: (Boolean,Uri?)->Unit) {
    val scan by vm.scanner.progress.collectAsStateWithLifecycle()
    val preparing by vm.preparingFolders.collectAsStateWithLifecycle()
    val fileOperation by vm.libraryFiles.progress.collectAsStateWithLifecycle()
    val receiving by vm.transfer.state.collectAsStateWithLifecycle()
    val editable=!preparing && !receiving.running
    var choose by remember { mutableStateOf<LibraryFolder?>(null) }; var remove by remember { mutableStateOf<LibraryFolder?>(null) }
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=18.dp)) {
        item {Panel(Modifier.fillMaxWidth()) {
            Text("ROM library",fontWeight=FontWeight.SemiBold,fontSize=20.sp)
            Text("Creates the full folder catalogue, including future systems and regional variants. Empty folders stay hidden. A folder alone does not add emulator support.",color=LocalTokens.current.muted,fontSize=13.sp)
            ConsoleButton(if(preparing)"Preparing folders…" else "Create ROM library",{prepare(true,null)},enabled=editable)
            if(receiving.running){Text("Stop receiving before changing ROM folders.",color=LocalTokens.current.muted);ConsoleButton("Stop receiving",vm::stopReceiver)}
            Text("Choose a parent folder to create RetrOS / ROMs, or use an existing library below. Mixed disc formats need a system folder.",color=LocalTokens.current.muted,fontSize=12.sp)
        }}
        item { FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { ConsoleButton("Add folder",pick,primary=true,enabled=!preparing);ConsoleButton("Scan library",vm::scan,enabled=!scan.running && !preparing);if(scan.running) ConsoleButton("Cancel scan",vm.scanner::cancel) } }
        if(fileOperation.message.isNotBlank())item {Panel(Modifier.fillMaxWidth()) {
            Text(fileOperation.message)
            if(fileOperation.running){if(fileOperation.total>0)LinearProgressIndicator(progress={fileOperation.completed.toFloat()/fileOperation.total},modifier=Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth());ConsoleButton("Stop import",vm.libraryFiles::cancel)}
        }}
        item { Panel(Modifier.fillMaxWidth()) { if(scan.running) LinearProgressIndicator(Modifier.fillMaxWidth()); Text(scan.message);Text("${scan.visited} files checked · ${scan.found} games found",color=LocalTokens.current.muted,fontSize=13.sp);scan.errors.distinct().take(8).forEach { Text(it,color=LocalTokens.current.error,fontSize=12.sp) } } }
        items(settings.folders,key={it.uri}) { folder->Panel(Modifier.fillMaxWidth()) {
            Text(folder.name,fontWeight=FontWeight.SemiBold,fontSize=20.sp)
            Text("System: ${if(folder.systemId=="unknown") "System folders, then file type" else Systems.byId(folder.systemId).name}",color=LocalTokens.current.muted)
            ConsoleButton(if(settings.values["rom_library"]==folder.uri)"Update ROM folders" else "Use as ROM library",{prepare(false,Uri.parse(folder.uri))},enabled=editable)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) { ConsoleButton("Choose system",{choose=folder},enabled=!preparing);ConsoleButton("Re-grant access",pick,enabled=!preparing);ConsoleButton("Remove folder",{remove=folder},enabled=!preparing && (!receiving.running || settings.values["transfer_folder"]!=folder.uri)) }
        } }
        item { Panel(Modifier.fillMaxWidth()) { Text("Sources",fontWeight=FontWeight.SemiBold);Text("USB drives, SD cards and document-provider folders can be used in place. Changes are checked automatically while RetrOS or companion sharing is active. Removed files and unavailable sources disappear from the library; reconnecting restores their saved history.",color=LocalTokens.current.muted,fontSize=13.sp);Text("Keep CUE/GDI tracks and M3U discs together. Import copies and verifies complete sets without overwriting different files.",color=LocalTokens.current.muted,fontSize=12.sp) } }
        item { FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) { ConsoleButton("Add sample library",{vm.action { vm.repository.demo(true) }}); ConsoleButton("Remove samples",{vm.action { vm.repository.demo(false) }}) } }
    }
    choose?.let { f->SelectionDialog("Folder system",Systems.all.filter {it.id !in setOf("android","pc","stream")}.map { it.id to if(it.id=="unknown") "System folders, then file type" else it.name },f.systemId,{vm.folderSystem(f,it);choose=null},{choose=null}) }
    remove?.let { f->ConsoleDialog(onDismissRequest={remove=null},title={Text("Remove ${f.name}?")},text={Text("Remove this folder and its entries from RetrOS. Files on your storage will stay untouched.")},confirmButton={ConsoleButton("Remove",{vm.removeFolder(f);remove=null})},dismissButton={ConsoleButton("Cancel",{remove=null})}) }
}

@Composable fun EmulatorsScreen(vm: AppViewModel,settings: Settings) {
    val providers by vm.providers.collectAsStateWithLifecycle()
    var coreSystem by remember { mutableStateOf("snes") };var coreText by remember(coreSystem,settings.values) { mutableStateOf(settings.values["core_$coreSystem"] ?: Systems.byId(coreSystem).core.orEmpty()) };var choose by remember { mutableStateOf(false) }
    val context=LocalContext.current
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item { Text("Download an emulator, confirm installation in Android, then open it once for setup. RetroArch also needs its console cores.",color=LocalTokens.current.muted,fontSize=13.sp) }
        item { ConsoleButton("Refresh installed emulators",vm::refreshEmulators) }
        items(providers,key={it.provider.id}) { p -> Panel(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) { Text(p.provider.name,fontSize=20.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f));Text(if(p.installed) "Installed · ${p.version}" else "Not installed",color=if(p.installed) LocalTokens.current.accentText else LocalTokens.current.muted,fontSize=12.sp) }
            Text(p.provider.systems.joinToString { Systems.byId(it).shortName },color=LocalTokens.current.muted,fontSize=12.sp)
            Text(p.provider.contract,color=LocalTokens.current.muted,fontSize=12.sp)
            Text("Launch compatibility depends on the installed version, core and storage access.",color=LocalTokens.current.muted,fontSize=12.sp)
            if(p.provider.id.startsWith("ppsspp")) Text("Open PPSSPP first and choose its Memory Stick folder before playing. Direct game launches can bypass this setup, leaving saves unavailable.",color=LocalTokens.current.muted,fontSize=12.sp)
            if(p.provider.id.startsWith("ppsspp")) Text("PPSSPP 1.20.4: pause and choose Exit to menu, then choose Exit in PPSSPP to return to RetrOS.",color=LocalTokens.current.muted,fontSize=12.sp)
            if(p.provider.id=="nethersx2") Text("Open NetherSX2 once, import your PS2 BIOS and complete setup. Keep BIOS files outside scanned game folders. Assign shared ISO/CHD/CSO files to PlayStation 2. Configure controls, memory cards and graphics in NetherSX2; achievement support depends on its version and the game's set.",color=LocalTokens.current.muted,fontSize=12.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                p.provider.downloadUrl?.let { url -> ConsoleButton("Download ${p.provider.downloadVersion} APK",{runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }.onFailure {vm.notify("No browser is available.")} },primary=!p.installed,modifier=Modifier.semanticsLabel("Download ${p.provider.name} APK")) }
                ConsoleButton("Official website",{runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(p.provider.website))) }.onFailure {vm.notify("No browser is available.")} })
                if(p.installed) ConsoleButton("Open emulator",{runCatching { context.packageManager.getLaunchIntentForPackage(p.provider.packageName)?.let(context::startActivity) }.onFailure {vm.notify("The emulator could not be opened.")} })
            }
        } }
        item { Panel(Modifier.fillMaxWidth()) {
            Eyebrow("RetroArch core preferences")
            ConsoleButton(Systems.byId(coreSystem).name+" ▾",{choose=true})
            org.retros.console.theme.ConsoleTextField(coreText,{coreText=it},label={Text("Installed core name or full core path")},singleLine=true,modifier=Modifier.consoleTextNavigation().fillMaxWidth())
            Text("Use the core installed in RetroArch. Defaults are recommendations, not confirmation that a core is available on your device. RetroArch requires its own storage permission. Some systems also need BIOS files you supply.",color=LocalTokens.current.muted,fontSize=12.sp)
            Text("RetroArch 1.22.2: after setup or before switching games, choose Main Menu → Quit RetroArch. If Play returns here immediately, try Play again once RetroArch has closed.",color=LocalTokens.current.muted,fontSize=12.sp)
            ConsoleButton("Save core choice",{vm.option("core_$coreSystem",coreText);vm.notify("Core preference saved.")})
        } }
    }
    if(choose) SelectionDialog("Console",Systems.all.filter { it.core!=null }.map { it.id to it.name },coreSystem,{coreSystem=it;choose=false},{choose=false})
}

@Composable fun DiagnosticsScreen(vm: AppViewModel,export: ()->Unit) {
    var selected by remember { mutableStateOf("Live device") }; var refresh by remember { mutableIntStateOf(0) }
    val capabilities=remember(selected,refresh) { vm.device.read(selected) }
    PageLazyColumn(verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item { ChoiceRow("Device profile",listOf("Live device","Low-end","Mid-range","High-end","Missing display"),selected) { selected=it } }
        items(capabilities) { cap -> Panel(Modifier.fillMaxWidth()) { Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) { Text(cap.name,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f));Text(cap.provenance.uppercase(),color=LocalTokens.current.accentText,fontSize=10.sp) };Text(cap.value,color=LocalTokens.current.muted) } }
        item { FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {ConsoleButton("Refresh",{refresh++});ConsoleButton("Export compatibility report",export)} }
        item { Panel(Modifier.fillMaxWidth()) { Eyebrow("Device compatibility database");Text(vm.device.candidates(),color=LocalTokens.current.muted);Text("These candidates have no hardware evidence. Your live detected facts and recorded game observations remain separate.",color=LocalTokens.current.muted,fontSize=12.sp) } }
        item { Panel(Modifier.fillMaxWidth()) { Eyebrow("Local crash diagnostics");val crash=remember(refresh) {vm.device.lastCrash()};Text(if(crash==null) "No local crash report recorded." else "Last interruption: ${crash.optString("exceptionType")} · ${crash.optString("occurredAt")}",color=LocalTokens.current.muted);Text("Exports include only the exception type and application stack locations. Messages, game paths, credentials and input are excluded. Nothing is uploaded automatically.",color=LocalTokens.current.muted,fontSize=12.sp);if(crash!=null)ConsoleButton("Clear crash report",{vm.device.clearCrash();refresh++}) } }
        item { Panel(Modifier.fillMaxWidth()) { Text("Repurpose with care",fontWeight=FontWeight.SemiBold);Text("Use a safe charger and ventilated enclosure. Stop using swollen, damaged or overheating batteries. Video output, charging pass-through and unattended boot require testing on each device. RetrOS cannot enable unsupported hardware.",color=LocalTokens.current.muted,fontSize=13.sp) } }
    }
}
@Composable fun AboutScreen() {
    var licence by remember {mutableStateOf<String?>(null)}
    var nativeNotices by remember {mutableStateOf(false)}
    PageScrollColumn(verticalArrangement=Arrangement.spacedBy(18.dp)) {
        SectionTitle("RetrOS","Version ${org.retros.console.BuildConfig.VERSION_NAME} · Native emulation preview")
        Panel(Modifier.fillMaxWidth()) { Text("Local by default",fontSize=20.sp,fontWeight=FontWeight.SemiBold);Text("No login is needed for your library. Online artwork and achievements are requested only when you use those features. Search titles and account credentials go only to the selected provider over HTTPS. No analytics or ROM uploads.",color=LocalTokens.current.muted);Text("Account details are encrypted using Android Keystore and excluded from Android backups. Compatibility exports contain device capabilities, not game names, paths or account credentials.",color=LocalTokens.current.muted) }
        Panel(Modifier.fillMaxWidth()) { Text("Licences & attribution",fontSize=20.sp,fontWeight=FontWeight.SemiBold);Text("RetrOS-authored source is Apache-2.0. The combined APK containing GPL native cores is distributed under GPLv3 conditions. Bundled cores and dependencies retain their individual licences, including applicable LGPL and MPL terms. Separately installed emulator apps have their own licences.",color=LocalTokens.current.muted);ConsoleButton("Native core & toolchain notices",{nativeNotices=true});Text("Artwork and trademarks remain with their rights holders. Selected artwork keeps its provider and artist credits. Fictional sample entries contain no ROMs.",color=LocalTokens.current.muted) }
        Panel(Modifier.fillMaxWidth()) { Text("Matching source",fontWeight=FontWeight.SemiBold);Text("Use the matching retros-corresponding-source.zip and its SHA-256 record supplied through the same release route as this APK. The archive includes application and core source, recorded modifications, notices, and build/relink instructions. Match its APK hash to this build; upstream links alone do not describe this modified combination.",color=LocalTokens.current.muted) }
        Panel(Modifier.fillMaxWidth()) {Text("Open-source notices",fontWeight=FontWeight.SemiBold);Text("The runtime inventory includes AndroidX's repackaged Protocol Buffers under BSD-3-Clause. Other resolved Android runtime artifacts declare Apache-2.0.",color=LocalTokens.current.muted);ConsoleButton("Apache License 2.0",{licence="Apache-2.0.txt"});ConsoleButton("Protocol Buffers BSD notice",{licence="protobuf-BSD-3-Clause.txt"});ConsoleButton("Runtime dependency inventory",{licence="runtime-inventory.json"});Text("System logos identify their respective platforms. Bundled images are listed as public domain or CC0 by Wikimedia Commons; trademarks belong to their owners. No endorsement is implied.",color=LocalTokens.current.muted);ConsoleButton("System logo credits",{licence="system-logos.json"})}
        Panel(Modifier.fillMaxWidth()) { Text("Android application",fontWeight=FontWeight.SemiBold);Text("This APK is not a replacement operating system. Device-specific firmware requires separate hardware testing, vendor support and recovery planning. No bootloader unlocking or firmware flashing is performed by this application.",color=LocalTokens.current.muted) }
    }
    licence?.let { name -> PackagedNoticeReader("licenses/$name",PackagedNotices.applicationFiles[name] ?: "Open-source notice") {licence=null} }
    if(nativeNotices) NativeNoticeBrowser {nativeNotices=false}
}
