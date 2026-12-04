@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import org.retros.console.AppViewModel
import org.retros.console.BuildConfig
import org.retros.console.data.Settings
import org.retros.console.emulation.catalog.*
import org.retros.console.emulation.runtime.NativeDiagnostics
import org.retros.console.emulation.runtime.NativeFirmwareFiles
import org.retros.console.emulation.runtime.NativeRuntime
import org.retros.console.emulation.settings.*
import org.retros.console.model.Systems
import org.retros.console.startup.ConsoleLauncher
import org.retros.console.theme.*
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.security.MessageDigest
import kotlin.math.roundToLong

private data class EmulationInspection(val manifest: CoreManifest, val packages: CorePackageScan, val firmware: Map<String, String>,val ps2PatchCount: Int)
private val emulationSections = listOf("Installed", "Available", "Compatibility", "Storage & BIOS", "Host settings", "Core options", "Shaders", "Advanced")

@Composable fun EmulationSettingsScreen(vm: AppViewModel, settings: Settings, navigate: (String) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val games by vm.games.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf("Installed") }
    var refresh by remember { mutableIntStateOf(0) }
    var inspection by remember { mutableStateOf<EmulationInspection?>(null) }
    var inspectionError by remember { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    var pendingFirmware by rememberSaveable { mutableStateOf("") }
    var firmwareFolderResult by rememberSaveable { mutableStateOf("") }
    var profileCoreId by rememberSaveable { mutableStateOf("") }
    var optionCategory by rememberSaveable {mutableStateOf("All")}
    var profileScope by rememberSaveable { mutableStateOf(CoreSettingsLayer.CORE.name) }
    var allCoreShaders by rememberSaveable {mutableStateOf(false)}
    var chooseShaderCore by rememberSaveable {mutableStateOf(false)}
    var hostScope by rememberSaveable { mutableStateOf(CoreSettingsLayer.CORE.name) }
    var profileConsole by rememberSaveable { mutableStateOf("") }
    var profileGameId by rememberSaveable { mutableStateOf("") }
    var chooseGame by remember { mutableStateOf(false) }
    var optionChoices by remember { mutableStateOf<CoreOptionDefinition?>(null) }
    val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
    val snapshotResult = remember(settings.values[NativeRuntime.PROVISION_KEY]) {
        runCatching { settings.values[NativeRuntime.PROVISION_KEY]?.let(CoreProvisionState::parse) ?: CoreProvisionState.empty() }
    }
    val state = snapshotResult.getOrNull()
    LaunchedEffect(refresh) {
        inspectionError = null
        runCatching {
            withContext(Dispatchers.IO) {
                org.retros.console.emulation.runtime.NativeSupplies.prepare(context)
                val manifest = NativeRuntime.manifest(context)
                val packages = CorePackageInspector.inspect(context, manifest)
                val folder = File(context.filesDir, "native-firmware")
                val firmware = manifest.cores.flatMap { it.firmware }.distinctBy { it.filename }.associate { it.filename to nativeFirmwareStatus(folder, it) }
                EmulationInspection(manifest, packages, firmware, runCatching {org.retros.console.emulation.runtime.Ps2PatchArchive.count(File(context.filesDir,"native-system/armsx2/pcsx2/resources/patches.zip"))}.getOrDefault(0))
            }
        }.onSuccess { inspection = it }.onFailure { inspectionError = "The core catalogue could not be verified. Your saved files have been kept." }
    }
    val current = inspection
    var ps2PatchFolder by rememberSaveable { mutableStateOf("patches") }
    val ps2ArchivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null)vm.action {
            writing=true
            try {
                val count=withContext(Dispatchers.IO) {
                    val task=kotlinx.coroutines.currentCoroutineContext()
                    val target=File(context.filesDir,"native-system/armsx2/pcsx2/resources/patches.zip")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        org.retros.console.emulation.runtime.Ps2PatchArchive.install(target,input) { task.ensureActive() }
                    } ?: error("The patch archive could not be opened.")
                }
                refresh++
                vm.notify("$count PS2 patch files imported. Relaunch the game to use this archive.")
            } finally { writing=false }
        }
    }
    val ps2PatchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.action {
            writing = true
            try {
                val name = withContext(Dispatchers.IO) {
                    val column = android.provider.OpenableColumns.DISPLAY_NAME
                    val name = context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: error("The selected file has no name.")
                    require(ps2PatchFolder in setOf("patches", "cheats"))
                    val gameFilename=org.retros.console.emulation.runtime.Ps2PatchArchive.gameFilename(name)
                    val directory = File(context.filesDir, "native-system/armsx2/pcsx2/$ps2PatchFolder")
                    require(directory.isDirectory || directory.mkdirs())
                    val bytes = context.contentResolver.openInputStream(uri)?.use {
                        org.retros.console.emulation.runtime.NativeContent.readBounded(it, 2 * 1024 * 1024)
                    } ?: error("The selected file could not be opened.")
                    require(bytes.isNotEmpty() && 0.toByte() !in bytes) { "Choose a text PNACH file." }
                    org.retros.console.emulation.runtime.SessionStorage.atomic(File(directory, gameFilename), bytes)
                    name
                }
                vm.notify("$name imported. Relaunch the game to load it.")
            } finally { writing = false }
        }
    }
    val switchFirmwarePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri->
        if(uri!=null)vm.action {
            writing=true
            try {
                val count=withContext(Dispatchers.IO) {
                    require(!org.retros.console.emulation.runtime.NativeLaunchSessions.activeCore("eden")) {"Exit the Switch game before replacing firmware."}
                    val task=kotlinx.coroutines.currentCoroutineContext()
                    context.contentResolver.openInputStream(uri)?.use {input->
                        org.retros.console.emulation.runtime.NativeSwitchFiles.install(File(context.filesDir,"native-system/switch"),input) {task.ensureActive()}
                    } ?: error("The firmware ZIP could not be opened.")
                }
                vm.notify("Switch firmware imported · $count files. It will be used on the next launch.");refresh++
            }finally {writing=false}
        }
    }
    val provisioner = remember(current, abi) { current?.let { CoreProvisioner(it.packages.candidates, NativeRuntime.HOST_VERSION, abi) } }
    fun provision(operation: CoreProvisionOperation, initial: CoreDescriptor? = null) {
        val manager = provisioner ?: return
        vm.action {
            writing = true
            try {
                vm.settingsRepository.updateOption(NativeRuntime.PROVISION_KEY) { raw ->
                    var fresh = raw?.let(CoreProvisionState::parse) ?: CoreProvisionState.empty()
                    if (operation is CoreProvisionOperation.Disable && fresh.entries[operation.coreId] == null && initial != null) {
                        fresh = manager.commit(fresh, manager.prepare(fresh, CoreProvisionOperation.Activate(CoreVersionPin.of(initial))))
                    }
                    manager.commit(fresh, manager.prepare(fresh, operation)).encode()
                }
                vm.notify("Core selection saved. Changes apply on the next game launch.")
            } finally { writing = false }
        }
    }
    val firmwareFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.action {
            writing = true
            try {
                val result = withContext(Dispatchers.IO) {
                    NativeFirmwareFiles.importFolder(context, org.retros.console.library.RomFolders.open(context, uri))
                }
                firmwareFolderResult = listOf(result.message, result.failed.take(3).joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · ")
                refresh++
            } finally { writing = false }
        }
    }
    val firmwarePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pendingFirmware.isNotBlank()) {
            val filename = pendingFirmware
            vm.action {
                writing = true
                try {
                    withContext(Dispatchers.IO) {
                        val expected = NativeRuntime.manifest(context).cores.flatMap { it.firmware }.firstOrNull { it.filename == filename }
                            ?: throw IllegalArgumentException("This firmware slot is no longer in the catalogue.")
                        context.contentResolver.openInputStream(uri)?.use { input -> NativeFirmwareFiles.replace(File(context.filesDir, "native-firmware"), expected, input) }
                            ?: throw IllegalArgumentException("The chosen firmware file could not be opened.")
                    }
                    refresh++
                    vm.notify("$filename imported. It will be used on the next compatible game launch.")
                } finally { writing = false; pendingFirmware = "" }
            }
        } else pendingFirmware = ""
    }
    val diagnosticsExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.action {
            writing = true
            try {
                withContext(Dispatchers.IO) {
                    val bytes = NativeDiagnostics(File(context.filesDir, "native-diagnostics")).export()
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                        ?: throw IllegalArgumentException("The chosen report destination could not be opened.")
                }
                vm.notify("Native reports exported to your chosen document.")
            } finally { writing = false }
        }
    }
    val coreGroups = current?.manifest?.cores?.groupBy { it.id }.orEmpty()
    LaunchedEffect(coreGroups.keys) { if (profileCoreId !in coreGroups) profileCoreId = coreGroups.keys.firstOrNull().orEmpty() }
    val profileCore = coreGroups[profileCoreId]?.let { versions ->
        state?.entries?.get(profileCoreId)?.active?.let { pin -> versions.singleOrNull { CoreVersionPin.of(it) == pin } }
            ?: if (state?.entries?.containsKey(profileCoreId) == true) null else CoreVersions.default(versions)
    }
    LaunchedEffect(profileCore?.id) { if (profileConsole !in profileCore?.systems.orEmpty()) profileConsole = profileCore?.systems?.firstOrNull().orEmpty() }
    val eligibleGames = remember(games, profileCore) { games.filter { !it.demo && it.systemId in profileCore?.systems.orEmpty() }.sortedBy { it.title.lowercase() } }
    val selectedGame = eligibleGames.firstOrNull { it.id == profileGameId }
    val layer = CoreSettingsLayer.valueOf(profileScope)
    val consoleId = if (layer == CoreSettingsLayer.GAME) selectedGame?.systemId ?: profileConsole else profileConsole
    val scopeId = when (layer) {
        CoreSettingsLayer.DEVICE -> NativeRuntime.deviceId()
        CoreSettingsLayer.CONSOLE -> consoleId
        CoreSettingsLayer.GAME -> selectedGame?.id.orEmpty()
        else -> profileCoreId
    }
    val profileKey = profileCore?.let { NativeRuntime.profileKey(it.id, layer, scopeId) }
    val profileResult = remember(profileCore, settings.values, consoleId, selectedGame?.id, layer) {
        runCatching {
            val core = profileCore ?: return@runCatching emptyMap<String, ResolvedCoreSetting>()
            NativeRuntime.resolvedOptions(core,consoleId,selectedGame?.id?.takeIf {layer==CoreSettingsLayer.GAME},settings.values)
        }
    }
    val editedValues = remember(profileCore, profileKey, settings.values) { runCatching { profileCore?.let { parseNativeProfile(profileKey?.let(settings.values::get), it.coreOptions) }.orEmpty() }.getOrDefault(emptyMap()) }
    fun profileChange(key: String, value: String?) {
        val core = profileCore ?: return
        val destination = profileKey ?: return
        if (scopeId.isBlank()) return
        vm.action {
            value?.let { core.coreOptions.validate(key, it) }
            vm.settingsRepository.updateOption(destination) { raw ->
                val values = parseNativeProfile(raw, core.coreOptions).toMutableMap()
                if (value == null) values.remove(key) else values[key] = value
                encodeNativeProfile(values)
            }
        }
    }
    fun source(core: CoreDescriptor) { activity?.let { if (!ConsoleLauncher.leave(it, Intent(Intent.ACTION_VIEW, Uri.parse(core.upstream.url)))) vm.notify("The source page could not be opened.") } }
    val hostLayer = CoreSettingsLayer.valueOf(hostScope)
    val hostKey = profileCore?.let { core ->
        val id = if (hostLayer == CoreSettingsLayer.GAME) selectedGame?.id else core.id
        id?.let { HostSettingsLayers.storageKey(core.id, hostLayer, it) }
    }
    val hostResult = remember(profileCore, hostLayer, selectedGame, settings.values) {
        runCatching {
            val core = requireNotNull(profileCore) { "Choose an available pinned core." }
            val layers = if (hostLayer == CoreSettingsLayer.GAME) {
                NativeRuntime.hostLayers(core, requireNotNull(selectedGame) { "Choose a game profile first." }, settings.values)
            } else {
                mapOf(CoreSettingsLayer.RECOMMENDED to core.id, CoreSettingsLayer.DEVICE to NativeRuntime.deviceId(), CoreSettingsLayer.CORE to core.id)
                    .mapValues { (scope, id) ->
                        val stored=settings.values[HostSettingsLayers.storageKey(core.id, scope, id)]?.let(HostSettingsLayers::parsePatch) ?: HostSettingsPatch()
                        if(scope==CoreSettingsLayer.RECOMMENDED)HostSettingsLayers.merge(NativeRuntime.recommendedHost(core,settings.values),stored) else stored
                    }
            }
            HostSettingsLayers.resolve(layers)
        }
    }
    fun changeHost(updated: HostSettings) {
        val key = hostKey ?: return
        val before = hostResult.getOrNull()?.settings ?: return
        val delta = HostSettingsLayers.diff(before, updated)
        if (delta.values.isEmpty() && delta.inputMapping.isEmpty()) return
        vm.action {
            vm.settingsRepository.updateOption(key) { raw ->
                HostSettingsLayers.encodePatch(HostSettingsLayers.merge(raw?.let(HostSettingsLayers::parsePatch) ?: HostSettingsPatch(), delta))
            }
        }
    }
    fun resetHost() {
        val key = hostKey ?: return
        vm.action { vm.settingsRepository.updateOption(key) { HostSettingsLayers.encodePatch(HostSettingsPatch()) } }
    }

    PageLazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item { Panel(Modifier.fillMaxWidth()) {
            ChoiceRow("", emulationSections, section) { section = it }
        } }
        if (inspectionError != null) item { EmptyPanel("Catalogue unavailable", inspectionError!!, "Try again", { refresh++ }) }
        if (current == null && inspectionError == null) item { Panel { CircularProgressIndicator(); Text("Checking packaged cores…") } }
        if (snapshotResult.isFailure) item { Panel {
            Text("Saved core selection needs attention", color = LocalTokens.current.error)
            Text("The selection record could not be read. Restore the bundled defaults to choose cores again; saves are retained.")
            ConsoleButton("Restore core selection defaults", { vm.action { vm.settingsRepository.updateOption(NativeRuntime.PROVISION_KEY) { CoreProvisionState.empty().encode() } } }, enabled = !writing)
        } }
        if (current != null) {
            when (section) {
                "Installed" -> {
                    val builds = current.packages.candidates.filter { abi in it.packaged.abis }.sortedWith(compareBy<CoreProvisionCandidate> { it.core.id }.thenByDescending { it.core.version })
                    state?.let { snapshot -> provisioner?.inspect(snapshot)?.filterValues { !it.available }?.forEach { (id, problem) ->
                        item { Panel {
                            Text("$id · saved version ${problem.entry.active.version} is unavailable", color = LocalTokens.current.error)
                            Text("Choose the bundled default to replace this pin. Existing save files are retained; states still require the core build that created them.", color = LocalTokens.current.muted)
                            if (CoreVersions.default(builds.filter { it.core.id == id }.map { it.core }) != null)
                                ConsoleButton("Use bundled default", { provision(CoreProvisionOperation.UseBundledDefault(id)) }, enabled = !writing)
                        } }
                    } }
                    if (builds.isEmpty()) item { EmptyPanel("No compatible cores packaged", "This build has no verified library entries for the device architecture.", "Refresh", { refresh++ }) }
                    items(builds, key = { "installed:${it.core.id}:${it.core.version}:${it.core.commit}" }) { candidate ->
                        val core = candidate.core
                        val entry = state?.entries?.get(core.id)
                        val pinned = entry?.active == CoreVersionPin.of(core)
                        val default = CoreVersions.default(builds.filter { it.core.id == core.id }.map { it.core })
                        val chosen = pinned || (entry == null && default === core)
                        val rollbackTarget = state?.let { provisioner?.rollbackTarget(it, core.id) }
                        val activate = state != null && provisioner?.let { runCatching { it.prepare(state, CoreProvisionOperation.Activate(CoreVersionPin.of(core))) }.isSuccess } == true
                        Panel(Modifier.fillMaxWidth()) {
                            Text("${core.displayName} · ${core.version}")
                            Text(core.systems.joinToString { Systems.byId(it).name }, color = LocalTokens.current.muted)
                            if (core.contentScope.isNotBlank()) Text(core.contentScope, color = LocalTokens.current.muted)
                            Text(if (chosen) { if (entry?.enabled == false) "Disabled · version pin kept" else if (pinned) "Enabled · pinned version" else "Enabled · bundled default" } else "Packaged alternate version")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ConsoleButton(if (pinned && entry?.enabled == true) "Pinned" else if (entry?.enabled == false && pinned) "Enable" else "Use this version", { provision(CoreProvisionOperation.Activate(CoreVersionPin.of(core))) }, enabled = activate && !writing && !(pinned && entry?.enabled == true))
                                if (chosen && entry?.enabled != false) ConsoleButton("Disable", { provision(CoreProvisionOperation.Disable(core.id), core) }, enabled = state != null && !writing)
                                if (chosen && rollbackTarget != null) ConsoleButton("Roll back to ${rollbackTarget.version}", { provision(CoreProvisionOperation.Rollback(core.id)) }, enabled = !writing)
                                if (entry != null && default === core) ConsoleButton("Use bundled default", { provision(CoreProvisionOperation.UseBundledDefault(core.id)) }, enabled = !writing)
                                ConsoleButton("Core options", { profileCoreId = core.id; section = "Core options" })
                                if(core.id=="armsx2")ConsoleButton("PS2 BIOS and patches", { section="Storage & BIOS" })
                            }
                            if (pinned && rollbackTarget == null) Text("No compatible packaged rollback is currently available.", color = LocalTokens.current.muted)
                            if (entry != null && default === core) Text("Using the bundled default enables this version on the next launch. Version-specific save-state checks still apply.", color = LocalTokens.current.muted)
                        }
                    }
                }
                "Available" -> {
                    val unavailable = current.manifest.cores.filter { core -> current.packages.candidates.none { it.core === core && abi in it.packaged.abis } }
                    if (unavailable.isEmpty()) item { Panel { Text("All catalogued core builds are packaged for this device."); Text("Additional cores are supplied by a reviewed RetrOS update.", color = LocalTokens.current.muted) } }
                    items(unavailable, key = { "available:${it.id}:${it.version}:${it.commit}" }) { core -> Panel(Modifier.fillMaxWidth()) {
                        Text("${core.displayName} · ${core.version}")
                        Text(if (abi !in core.abis) "This build does not support the device architecture." else "The matching core library is not in this APK.", color = LocalTokens.current.muted)
                        ConsoleButton("View upstream project", { source(core) })
                    } }
                    current.packages.issues.forEach { issue -> item { Text(issue, color = LocalTokens.current.error) } }
                }
                "Compatibility" -> {
                    item { Panel { Text("Packaging and compatibility are checked separately."); Text("Experimental means this exact device, host version and video format have no passing catalogue test. It does not mean that every game works.", color = LocalTokens.current.muted) } }
                    items(current.manifest.cores, key = { "compatibility:${it.id}:${it.version}:${it.commit}" }) { core -> Panel(Modifier.fillMaxWidth()) {
                        Text("${core.displayName} · ${core.version}")
                        if (core.contentScope.isNotBlank()) Text(core.contentScope, color = LocalTokens.current.muted)
                        val catalog = CoreCatalog(current.manifest, NativeRuntime.HOST_VERSION, current.packages.installed, packagedVersions = current.packages.candidates)
                        core.systems.forEach { system ->
                            val status = catalog.compatibility(core, CoreRequest(system, core.contentExtensions.first(), abi, deviceId = NativeRuntime.deviceId()))
                            Text("${Systems.byId(system).shortName}: ${when (status) { CompatibilityStatus.PASSED -> "Verified for this device and host"; CompatibilityStatus.PARTIAL -> "Partially verified"; CompatibilityStatus.FAILED -> "Known compatibility failure"; CompatibilityStatus.UNTESTED -> "Experimental · no matching device test" }}")
                        }
                    } }
                }
                "Storage & BIOS" -> {
                    item { Panel {
                        Text("BIOS folder")
                        Text("RetrOS imports recognised files from the BIOS folder in your ROM library. You can also choose a folder on this device or a USB drive.", color = LocalTokens.current.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ConsoleButton("Import BIOS folder", { firmwareFolderPicker.launch(null) }, enabled = !writing)
                            ConsoleButton("Manage ROM folders", { navigate("Folders") })
                        }
                        if (firmwareFolderResult.isNotEmpty()) Text(firmwareFolderResult)
                    } }
                    val firmware = current.manifest.cores.filterNot {it.id=="armsx2"}.flatMap { core -> core.firmware.map { core to it } }.groupBy { it.second.filename }.values.toList()
                    if(current.manifest.cores.any {it.id=="armsx2"}) item { Panel {
                        Text("PlayStation 2 BIOS")
                        Text("Import one 4 MiB BIOS from your own PS2. ARMSX2 can automatically select it. Extra slots let you keep other regions.",color=LocalTokens.current.muted)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            org.retros.console.emulation.runtime.ArmsxAssets.biosNames.forEachIndexed { index,name ->
                                val present = current.firmware[name]?.startsWith("Present")==true
                                ConsoleButton("${if(present)"Replace" else "Import"} BIOS ${index+1}", {
                                    pendingFirmware=name;firmwarePicker.launch(arrayOf("*/*"))
                                },enabled=!writing)
                            }
                        }
                        Text("Game patches and cheats")
                        Text(if(current.ps2PatchCount>0)"${current.ps2PatchCount} patch files installed. Enable widescreen or progressive scan in ARMSX2 → Patches." else "RetrOS downloads the recommended ARMSX2 collection on first launch. You can retry or import your own ZIP.",color=LocalTokens.current.muted)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            if(current.ps2PatchCount==0)ConsoleButton("Get recommended patches", { vm.action {
                                writing=true
                                try {
                                    val count=withContext(Dispatchers.IO) {org.retros.console.emulation.runtime.NativeSupplies.recommendedPatches(context)}
                                    refresh++;vm.notify("$count PS2 patch files installed.")
                                } finally {writing=false}
                            } },enabled=!writing)
                            ConsoleButton(if(current.ps2PatchCount>0)"Replace patch archive" else "Import patch archive", {ps2ArchivePicker.launch(arrayOf("application/zip","application/octet-stream","*/*"))},enabled=!writing)
                            ConsoleButton("Import patch", { ps2PatchFolder="patches";ps2PatchPicker.launch(arrayOf("*/*")) }, enabled=!writing)
                            ConsoleButton("Import cheats", { ps2PatchFolder="cheats";ps2PatchPicker.launch(arrayOf("*/*")) }, enabled=!writing)
                        }
                    } }
                    if(current.manifest.cores.any {it.id=="eden"})item { Panel {
                        Text("Switch system firmware")
                        Text("Import your own firmware ZIP when a game needs it. Homebrew NRO can run without keys or firmware.",color=LocalTokens.current.muted)
                        ConsoleButton(if(writing)"Importing…" else "Import firmware ZIP",{switchFirmwarePicker.launch(arrayOf("application/zip","application/octet-stream"))},enabled=!writing)
                    } }
                    if (firmware.isEmpty()) item { Panel { Text("The currently catalogued cores require no user-supplied firmware.") } }
                    items(firmware, key = { "firmware:${it.first().second.filename}" }) { consumers -> Panel(Modifier.fillMaxWidth()) {
                        val file = consumers.first().second
                        val geolith = consumers.any { it.first.id == "geolith" }
                        Text("${consumers.map { it.first.displayName }.distinct().joinToString(" / ")} · ${file.filename}")
                        Text(when {
                            consumers.any { it.first.id=="eden" } -> "Supply your own keys for encrypted game dumps. Homebrew NRO does not need them."
                            geolith -> "Required for Geolith's ${if(file.filename=="neogeo.zip")"MVS (arcade)" else "AES (home console)"} mode${if(file.filename=="neogeo.zip")" and MAME Neo Geo games" else ""}. Import your own BIOS for the selected system type."
                            consumers.any { it.second.required } -> "Required for this core."
                            else -> "Optional. Basic emulation is available without this file."
                        })
                        file.sizeBytes?.let { Text("Expected size: $it bytes", color = LocalTokens.current.muted) }
                        Text(current.firmware[file.filename].orEmpty().let {if(geolith)it.removeSuffix(" · optional") else it}, color = LocalTokens.current.muted)
                        ConsoleButton(if (current.firmware[file.filename]?.startsWith("Present") == true) "Replace ${file.filename}" else "Import ${file.filename}", {
                            pendingFirmware = file.filename
                            runCatching { firmwarePicker.launch(arrayOf("*/*")) }.onFailure { pendingFirmware = ""; vm.notify("The firmware file picker could not be opened.") }
                        }, enabled = !writing)
                    } }
                    item { ConsoleButton("Refresh storage status", { refresh++ }, enabled = !writing) }
                }
                "Host settings", "Shaders" -> {
                    item { Panel(Modifier.fillMaxWidth()) {
                        if(section=="Shaders") {
                            ChoiceRow("Save changes for",listOf("All cores","Core","Game"),if(allCoreShaders)"All cores" else if(hostLayer==CoreSettingsLayer.GAME)"Game" else "Core") {
                                allCoreShaders=it=="All cores"
                                if(!allCoreShaders)hostScope=it.uppercase(java.util.Locale.ROOT)
                            }
                            if(!allCoreShaders)ConsoleButton("Core · ${profileCore?.displayName ?: profileCoreId}",{chooseShaderCore=true},enabled=coreGroups.isNotEmpty())
                            if(chooseShaderCore) SelectionDialog("Choose native core",coreGroups.map {(id,versions)->id to versions.first().displayName}.sortedBy {it.second},profileCoreId,
                                {profileCoreId=it;profileGameId="";chooseShaderCore=false},{chooseShaderCore=false})
                        } else {
                            ChoiceRow("Core", coreGroups.keys.toList(), profileCoreId) { profileCoreId = it; profileGameId = "" }
                            Text("Configure gameplay controls, picture, audio and autosave before starting a game. Saved changes apply on the next launch.", color = LocalTokens.current.muted)
                        }
                        if (hostLayer == CoreSettingsLayer.GAME && (section!="Shaders" || !allCoreShaders)) {
                            ChoiceRow("Console", profileCore?.systems.orEmpty().toList(), profileConsole) { profileConsole = it; profileGameId = "" }
                            ConsoleButton(selectedGame?.title ?: "Choose game", { chooseGame = true }, enabled = eligibleGames.any { it.systemId == profileConsole })
                            if (eligibleGames.none { it.systemId == profileConsole }) Text("Import a matching game to create a game profile.", color = LocalTokens.current.muted)
                        }
                        if(section!="Shaders")Text("Core settings inherit device and recommended values. Game settings also include console and core values. Session overrides are temporary and are set while playing.", color = LocalTokens.current.muted)
                    } }
                    val resolution = hostResult.getOrNull()
                    if(section=="Shaders" && allCoreShaders) item {
                        ShaderSettingsPanel(NativeRuntime.globalShader(settings.values),
                            {value -> vm.action {vm.settingsRepository.option(NativeRuntime.GLOBAL_SHADER_KEY,value.encode())}},
                            {vm.action {vm.settingsRepository.option(NativeRuntime.GLOBAL_SHADER_KEY,"off")}},inheritLabel="Reset to Off")
                    } else if(section=="Shaders" && resolution!=null && hostKey!=null) item {
                        ShaderSettingsPanel(resolution.settings.shader,{ changeHost(resolution.settings.copy(shader=it)) },{
                            vm.action {vm.settingsRepository.updateOption(hostKey) {raw -> HostSettingsLayers.encodePatch(HostSettingsLayers.resetField(raw?.let(HostSettingsLayers::parsePatch) ?: HostSettingsPatch(),"videoShader"))}}
                        })
                    } else if (resolution != null && hostKey != null) {
                        item {
                            NativeHostSettingsPanel(resolution.settings, hostLayer, ::changeHost, { hostScope = it.name }, ::resetHost,
                                availableScopes = listOf(CoreSettingsLayer.CORE, CoreSettingsLayer.GAME),coreId=profileCoreId,onShaders={section="Shaders"})
                        }
                        item { Panel(Modifier.fillMaxWidth()) {
                            Eyebrow("Effective setting sources")
                            HostSettingsLayers.schema.options.forEach { option ->
                                Text("${option.label}: ${resolution.origins.getValue(option.key).name.lowercase(java.util.Locale.ROOT)}", color = LocalTokens.current.muted)
                            }
                            Text("Input mappings inherit per key. Changing one control keeps the other inherited mappings.", color = LocalTokens.current.muted)
                        } }
                    } else item { Panel(Modifier.fillMaxWidth()) {
                        ChoiceRow("Save changes for", listOf("Core", "Game"), if (hostLayer == CoreSettingsLayer.GAME) "Game" else "Core") { hostScope = it.uppercase(java.util.Locale.ROOT) }
                        Text(when {
                            profileCore == null -> "Choose an available pinned core before editing its host settings."
                            hostLayer == CoreSettingsLayer.GAME && selectedGame == null -> "Choose a game above to edit its host settings."
                            else -> "One saved host profile is invalid. Reset the selected profile, or select the inherited core profile to repair it."
                        }, color = LocalTokens.current.muted)
                        if (hostKey != null) ConsoleButton("Reset selected host profile", ::resetHost)
                    } }
                }
                "Core options" -> {
                    item { Panel(Modifier.fillMaxWidth()) {
                        ChoiceRow("Core", coreGroups.keys.toList(), profileCoreId) { profileCoreId = it; profileGameId = "" }
                        ConsoleButton("Video shaders",{ section="Shaders" })
                        ChoiceRow("Save changes for", listOf("Core", "Device", "Console", "Game"), profileScope.lowercase(java.util.Locale.ROOT).replaceFirstChar(Char::uppercase)) { profileScope = it.uppercase(java.util.Locale.ROOT) }
                        if (layer == CoreSettingsLayer.CONSOLE || layer == CoreSettingsLayer.GAME) ChoiceRow("Console", profileCore?.systems.orEmpty().toList(), profileConsole) { profileConsole = it; profileGameId = "" }
                        if (layer == CoreSettingsLayer.GAME) ConsoleButton(selectedGame?.title ?: "Choose game", { chooseGame = true }, enabled = eligibleGames.isNotEmpty())
                        Text("Order: recommended → device → console → core → game → session. A more specific layer can override the value edited here.", color = LocalTokens.current.muted)
                        if (profileResult.isFailure) Text("One saved option layer is invalid. Select its scope and reset that layer to restore inherited values.", color = LocalTokens.current.error)
                        if (profileCore == null) Text("Choose an available pinned core before editing its options.", color = LocalTokens.current.muted)
                        else if (profileCore.coreOptions.options.isEmpty()) Text("This core has no exposed options in this build.", color = LocalTokens.current.muted)
                        if (layer == CoreSettingsLayer.GAME && eligibleGames.isEmpty()) Text("No matching imported games are available for a game profile.", color = LocalTokens.current.muted)
                        val defaults = NativeDeviceDefaults.label(NativeRuntime.deviceId(),profileCore?.id) ?: "Core"
                        Text("$defaults defaults · resets changes saved for this ${layer.name.lowercase()}.",color=LocalTokens.current.muted)
                        ConsoleButton("Return to defaults", { profileKey?.let { key -> vm.action {
                            vm.settingsRepository.clearOption(key)
                            vm.notify("Restored inherited settings for this ${layer.name.lowercase()}.")
                        } } }, enabled = profileCore != null && scopeId.isNotBlank())
                    } }
                    val editable = profileCore != null && profileResult.isSuccess && scopeId.isNotBlank()
                    item {FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        (listOf("All")+profileCore?.coreOptions?.options.orEmpty().map {it.category}.distinct()).forEach {category->ConsoleButton(category,{optionCategory=category},primary=category==optionCategory)}
                    }}
                    items(profileCore?.coreOptions?.options.orEmpty().filter {optionCategory=="All" || it.category==optionCategory}, key = { "option:${profileCoreId}:${it.key}" }) { option ->
                        val effective = profileResult.getOrNull()?.get(option.key)
                        val value = editedValues[option.key] ?: effective?.value ?: option.defaultValue
                        val optionEditable=editable && option.unavailableReason.isBlank()
                        Panel(Modifier.fillMaxWidth()) {
                            Text(option.label)
                            if(option.description.isNotBlank())Text(option.description,color=LocalTokens.current.muted)
                            if(option.unavailableReason.isNotBlank())Text(option.unavailableReason,color=LocalTokens.current.secondaryText)
                            if (option.restartRequired) Text("Requires a fresh game launch.", color = LocalTokens.current.muted)
                            if (effective != null) Text("Effective: ${effective.value} · ${if (effective.schemaDefault) "core default" else effective.layer.name.lowercase()}", color = LocalTokens.current.muted)
                            when (option.type) {
                                CoreOptionType.CHOICE -> ConsoleButton(option.displayValue(value), { optionChoices = option }, enabled = optionEditable)
                                CoreOptionType.BOOLEAN -> if (optionEditable) SettingToggle(option.label, "Saved for ${layer.name.lowercase()} scope", value == "true") { profileChange(option.key, it.toString()) } else Text(value)
                                CoreOptionType.INTEGER, CoreOptionType.DECIMAL -> if (optionEditable) {
                                    PersistedNumericCoreOption(option, value, profileKey) { profileChange(option.key, it) }
                                } else Text(value)
                                CoreOptionType.TEXT -> {
                                    var draft by remember(profileKey, option.key, value) { mutableStateOf(value) }
                                    org.retros.console.theme.ConsoleTextField(draft, { draft = it.take(option.maxLength) }, label = { Text(option.label) }, enabled = optionEditable, singleLine = true, modifier = Modifier.consoleTextNavigation().fillMaxWidth())
                                    ConsoleButton("Save ${option.label}", { profileChange(option.key, draft) }, enabled = optionEditable && option.accepts(draft))
                                }
                            }
                            ConsoleButton("Inherit ${option.label}", { profileChange(option.key, null) }, enabled = editable && option.key in editedValues)
                        }
                    }
                }
                "Advanced" -> {
                    item { Panel(Modifier.fillMaxWidth()) {
                        SettingToggle("Collect native performance reports", "Off by default. Keeps the last 20 reports on this device. Changes apply to the next game session.",
                            NativeDiagnostics.enabled(settings.values)) { vm.option(NativeDiagnostics.SETTING_KEY, it.toString()) }
                        Text("Reports include core and host versions, device model, active play duration, frame-rate summaries, audio underruns and a fixed outcome. Game names, content, paths, inputs, accounts and core logs are excluded.", color = LocalTokens.current.muted)
                        Text("Reports stay local until you choose an export destination. Turning collection off keeps earlier reports available to export.", color = LocalTokens.current.muted)
                        ConsoleButton("Export native reports", {
                            runCatching { diagnosticsExport.launch("retros-native-diagnostics.json") }
                                .onFailure { vm.notify("A document picker could not be opened for the report export.") }
                        }, enabled = !writing)
                    } }
                    item { Panel(Modifier.fillMaxWidth()) {
                        Text("Native host ${NativeRuntime.HOST_VERSION} · $abi")
                        Text("${current.packages.candidates.size} packaged core builds · selection revision ${state?.revision ?: "unreadable"}", color = LocalTokens.current.muted)
                        Text("Core changes apply on the next launch and retain ROMs and saves. Save states still require matching core versions.", color = LocalTokens.current.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ConsoleButton("Refresh packaged cores", { refresh++ })
                            ConsoleButton("Controller setup", { navigate("Controllers") })
                            ConsoleButton("External emulator setup", { navigate("Emulators") })
                            if (BuildConfig.DEBUG && activity != null) ConsoleButton("Run original Game Boy diagnostic", { runCatching { NativeRuntime.diagnostic(activity, settings.theme, settings.values) }.onFailure { vm.notify("The diagnostic could not be opened.") } })
                        }
                    } }
                    items(current.manifest.cores, key = { "source:${it.id}:${it.version}:${it.commit}" }) { core -> Panel(Modifier.fillMaxWidth()) {
                        Text("${core.displayName} · ${core.version}")
                        Text("Source revision ${core.commit}", color = LocalTokens.current.muted)
                        Text(core.spdx, color = LocalTokens.current.muted)
                        ConsoleButton("View upstream project", { source(core) })
                    } }
                }
            }
        }
    }
    optionChoices?.let { option -> SelectionDialog(option.label, option.choices.map { it to option.displayValue(it) }, editedValues[option.key] ?: profileResult.getOrNull()?.get(option.key)?.value ?: option.defaultValue,
        { value -> profileChange(option.key, value); optionChoices = null }, { optionChoices = null }) }
    if (chooseGame) SelectionDialog("Choose game profile", eligibleGames.filter { it.systemId == profileConsole }.map { it.id to it.title }, profileGameId,
        { profileGameId = it; chooseGame = false }, { chooseGame = false })
}

/** Keep exact values when the controller slider cannot represent accepted, distinct steps. */
@Composable internal fun PersistedNumericCoreOption(option: CoreOptionDefinition, value: String, profileKey: String?, onChange: (String) -> Unit) {
    val minimum = option.minimum!!
    val maximum = option.maximum!!
    val range = minimum.toFloat()..maximum.toFloat()
    val increment = if (option.type == CoreOptionType.INTEGER) 1f else (range.endInclusive - range.start) / 100f
    fun encode(number: Float): String = if (option.type == CoreOptionType.INTEGER) number.toDouble().coerceIn(minimum, maximum).roundToLong().toString()
        else BigDecimal.valueOf(number.toDouble().coerceIn(minimum, maximum)).round(MathContext(7, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
    // Match the live editor's safe-step policy; persistent profiles must not round to four decimals.
    val sliderSafe = range.start.isFinite() && range.endInclusive.isFinite() && range.start < range.endInclusive && increment.isFinite() && increment > 0 &&
        range.start + increment > range.start && range.endInclusive - increment < range.endInclusive &&
        (if (option.type == CoreOptionType.INTEGER) minimum >= -16_777_216 && maximum <= 16_777_216 else {
            val samples = (0..100).map { step -> encode((range.start.toDouble() + (range.endInclusive.toDouble() - range.start) * step / 100).toFloat()) }
            samples.all(option::accepts) && samples.distinct().size == samples.size
        })
    if (sliderSafe) SettingSlider(option.label, value.toFloat().coerceIn(range), range, { number ->
        val encoded = encode(number)
        if (option.accepts(encoded)) onChange(encoded)
    }, value, increment)
    else {
        var draft by remember(profileKey, option.key, value) { mutableStateOf(value) }
        org.retros.console.theme.ConsoleTextField(draft, { draft = it.take(option.maxLength) }, label = { Text("${option.label} value") }, singleLine = true, modifier = Modifier.consoleTextNavigation().fillMaxWidth())
        ConsoleButton("Save ${option.label}", { onChange(draft) }, enabled = draft != value && option.accepts(draft))
    }
}

internal fun parseNativeProfile(raw: String?, schema: CoreOptionSchema): Map<String, String> = NativeRuntime.profileValues(raw, schema)
internal fun encodeNativeProfile(values: Map<String, String>) = JSONObject().put("schema", 1).put("values", JSONObject(values)).toString()

private fun nativeFirmwareStatus(directory: File, expected: CoreFirmware): String {
    val file = File(directory, expected.filename)
    if (!file.isFile) return if (expected.required) "Not installed · required" else "Not installed · optional"
    if (file.length() !in 1..8 * 1024 * 1024L) return "Present, but outside the accepted size range"
    if (expected.sizeBytes != null && file.length() != expected.sizeBytes.toLong()) return "Present, but not the expected ${expected.sizeBytes}-byte firmware"
    if (expected.sha256 == null) return "Present · ${file.length()} bytes · no catalogue checksum supplied"
    val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
    return if (hash in expected.alternateSha256) "Present · verified open-source replacement" else if(expected.acceptsHash(hash)) "Present · verified checksum" else "Present, but checksum does not match"
}
