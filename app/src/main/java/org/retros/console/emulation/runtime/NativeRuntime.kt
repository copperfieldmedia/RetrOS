package org.retros.console.emulation.runtime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.retros.console.emulation.catalog.*
import org.retros.console.emulator.LaunchResult
import org.retros.console.execution.*
import org.retros.console.model.Game
import org.retros.console.theme.ThemeSpec
import org.retros.console.emulation.settings.*

object NativeRuntime {
    const val HOST_VERSION=2
    const val PROVISION_KEY="native.provision.v1"
    @Volatile private var cachedManifest: CoreManifest?=null
    fun manifest(context: Context): CoreManifest=cachedManifest ?: synchronized(this) {
        cachedManifest ?: CoreManifest.parse(context.assets.open("core-manifest.json").bufferedReader().use {it.readText()}).also {cachedManifest=it}
    }
    fun deviceId()="${Build.MANUFACTURER}/${Build.MODEL}"
    suspend fun pinForLaunch(context: Context,repository: org.retros.console.data.SettingsRepository,coreId: String) = withContext(Dispatchers.IO) {
        val catalogue=manifest(context);val scan=CorePackageInspector.inspect(context,catalogue)
        val provisioner=CoreProvisioner(scan.candidates,HOST_VERSION,Build.SUPPORTED_ABIS.first())
        repository.updateOption(PROVISION_KEY) {raw ->
            val state=raw?.let(CoreProvisionState::parse) ?: CoreProvisionState.empty()
            if(state.entries.containsKey(coreId))state.encode() else {
                val packaged=scan.installed[coreId] ?: throw IllegalArgumentException("This core is not packaged for the device.")
                val selected=catalogue.cores.first {it.id==coreId && it.version==packaged.version && it.commit==packaged.commit}
                val plan=provisioner.prepare(state,CoreProvisionOperation.Activate(CoreVersionPin.of(selected)))
                provisioner.commit(state,plan).encode()
            }
        }
    }
    fun resolvedOptions(core: CoreDescriptor,console: String,gameId: String?,values: Map<String,String>,device: String=deviceId()): Map<String,ResolvedCoreSetting> {
        val identifiers=mapOf(CoreSettingsLayer.RECOMMENDED to core.id,CoreSettingsLayer.DEVICE to device,
            CoreSettingsLayer.CONSOLE to console,CoreSettingsLayer.CORE to core.id) +
            (gameId?.let { mapOf(CoreSettingsLayer.GAME to it) } ?: emptyMap())
        val layers=identifiers.mapValues {(layer,id) ->
            val saved=profileValues(values[profileKey(core.id,layer,id)],core.coreOptions)
            if(layer==CoreSettingsLayer.RECOMMENDED) NativeDeviceDefaults.values(core,device)+saved else saved
        }
        return CoreSettingsSnapshots.from(core.coreOptions,layers).resolve(core.coreOptions)
    }
    fun coreOptions(core: CoreDescriptor,game: Game,values: Map<String,String>)=
        launchOptions(core,game.systemId,game.id,values)
    fun launchOptions(core: CoreDescriptor,console: String,gameId: String,values: Map<String,String>,device: String=deviceId()): Map<String,String> {
        return resolvedOptions(core,console,gameId,values,device)
            .filter {(key,value)->when(core.id) {
                "dolphin"->core.coreOptions.byKey.getValue(key).unavailableReason.isBlank() && !value.schemaDefault &&
                    (value.layer!=CoreSettingsLayer.RECOMMENDED || value.value!=core.coreOptions.byKey.getValue(key).defaultValue)
                "eden"->core.coreOptions.byKey.getValue(key).unavailableReason.isBlank()
                else->true // Libretro profiles also enforce safe defaults for unsupported ports/features.
            }}
            .mapValues {it.value.value}
    }
    /** Read old profiles without reintroducing an option the single-player host cannot provide. */
    fun profileValues(raw: String?,schema: CoreOptionSchema): Map<String,String> {
        if(raw==null)return emptyMap()
        require(raw.length<=65536) {"Core profile is too large."}
        val json=JSONObject(raw)
        require(json.get("schema")==1 && json.keys().asSequence().toSet()==setOf("schema","values")) {"Core profile needs migration."}
        val entries=json.getJSONObject("values");require(entries.length()<=256)
        return buildMap {
            for(key in entries.keys()) {
                val value=entries.get(key);require(value is String)
                // Only this retired field and its previously accepted values are ignored.
                // Unknown/malformed values still fail validation; unrelated overrides survive.
                val retired=key=="blastem_io_2" && (key !in schema.byKey || schema.byKey[key]?.unavailableReason?.isNotBlank()==true) &&
                    "blastem_io_1" in schema.byKey && value in setOf("gamepad6.2","gamepad3.2","none")
                if(!retired){schema.validate(key,value);if(schema.byKey.getValue(key).unavailableReason.isBlank())put(key,value)}
            }
        }
    }
    fun profileKey(core: String,layer: CoreSettingsLayer,id: String)="native.profile.$core.${layer.name.lowercase(java.util.Locale.ROOT)}.${storageKey(id)}"
    fun extension(game: Game)=game.relativePath.ifBlank {Uri.parse(game.uri).lastPathSegment.orEmpty()}.substringAfterLast('.',"").lowercase(java.util.Locale.ROOT)
    /** PS1 ZIP/7z discs are staged with their tracks. Arcade archives stay intact. */
    fun requestExtension(core: CoreDescriptor?,extension: String): String {
        if(core==null || extension in core.contentExtensions)return extension
        if(core.id=="azahar" && extension=="cia")return "cxi"
        if(extension in setOf("zip","7z") && core.systems.any {it in setOf("psx","ps1")})return core.contentExtensions.first()
        if(extension!="zip")return extension
        val extractsArchive=core.systems.any {it in setOf("nds","n3ds")} || core.systems.none {it in setOf("psx","ps1","ps2","gc","gamecube","psp","wii","wiiu","dreamcast","neogeo","switch","arcade")}
        return if(extractsArchive)core.contentExtensions.first() else extension
    }
    fun providers(context: Context): List<GameExecutionProvider> = runCatching {manifest(context).cores.distinctBy {it.id}.map {NativeExecutionProvider(context,it.id)}}.getOrDefault(emptyList())
    fun diagnostic(activity: Activity,theme: ThemeSpec,values: Map<String,String>) {
        check(org.retros.console.BuildConfig.DEBUG)
        val state=values[PROVISION_KEY]?.let(CoreProvisionState::parse) ?: CoreProvisionState.empty()
        val selection=state.entries["sameboy"]
        check(selection?.enabled!=false) {"Enable SameBoy before running the diagnostic."}
        val builds=manifest(activity).cores.filter {it.id=="sameboy"}
        val core=if(selection!=null)builds.single {CoreVersionPin.of(it)==selection.active} else requireNotNull(CoreVersions.default(builds))
        val game=Game("retros-original-diagnostic","RetrOS Game Boy diagnostic","gb","retros-test://diagnostic",relativePath="retros-diagnostic.gb")
        dispatch(activity,sessionIntent(activity,core,game,theme,values),values)
    }
    fun dispatch(activity: Activity,intent: Intent,values: Map<String,String>) {
        val snapshot=JSONObject(intent.getStringExtra("native_session")!!)
        val token=snapshot.getString("token")
        val options=org.retros.console.display.DisplayRouting.gameOptions(activity,intent,values)
        val manager=org.retros.console.display.ExternalDisplayManager.from(activity)
        NativeLaunchSessions.register(token,snapshot.getString("core"),snapshot.getString("game"),snapshot.optString("system"))
        manager?.nativeBegin(token,NativeLaunchSessions.identity(token)!!.generation)
        try {
            if(org.retros.console.display.DisplayRouting.gameTarget(activity,intent,values)?.let {it>0}==true)
                runCatching {org.retros.console.startup.ConsoleLauncher.prepareExternalHome(activity)}
            activity.startActivity(intent,options)
        }catch(e: Exception){manager?.nativeEnd(token,true);throw e}
    }
    fun hostLayers(core: CoreDescriptor,game: Game,values: Map<String,String>): Map<CoreSettingsLayer,HostSettingsPatch> {
        val ids=mapOf(CoreSettingsLayer.RECOMMENDED to core.id,CoreSettingsLayer.DEVICE to deviceId(),CoreSettingsLayer.CONSOLE to game.systemId,CoreSettingsLayer.CORE to core.id,CoreSettingsLayer.GAME to game.id)
        return ids.mapValues {(layer,id)->
            val stored=values[HostSettingsLayers.storageKey(core.id,layer,id)]?.let(HostSettingsLayers::parsePatch)
            if(layer==CoreSettingsLayer.RECOMMENDED)HostSettingsLayers.merge(recommendedHost(core,values),stored ?: HostSettingsPatch()) else stored ?: HostSettingsPatch()
        }
    }
    const val GLOBAL_SHADER_KEY = "native.video.shader.default"
    fun globalShader(values: Map<String,String>) = values[GLOBAL_SHADER_KEY]?.let {
        runCatching {org.retros.console.emulation.shaders.ShaderSelection.parse(it)}.getOrNull()
    } ?: org.retros.console.emulation.shaders.ShaderSelection()
    fun recommendedHost(core: CoreDescriptor, values: Map<String,String> = emptyMap())=HostSettingsPatch(
        values=if(GLOBAL_SHADER_KEY in values)mapOf("videoShader" to globalShader(values).encode()) else emptyMap(),inputMapping=when {
        core.systems.any {it in setOf("n64","psx","ps1")} || core.id=="armsx2" -> mapOf(96 to 0,97 to 8,99 to 1,100 to 9)
        core.id=="dolphin" -> mapOf(103 to 13,104 to null,105 to null) // RB=Z; LT/RT retain analogue pressure through the backend.
        else -> emptyMap()
    })
    fun sessionIntent(context: Context,core: CoreDescriptor,game: Game,theme: ThemeSpec,values: Map<String,String>): Intent {
        val controller=org.retros.console.input.ControllerBindings.config.value
        val references=org.retros.console.library.GameMedia.decode(game.media).filter {it.kind=="manual" || it.kind=="guide"}
        val snapshot=JSONObject().put("schema",1).put("token",java.util.UUID.randomUUID().toString()).put("core",core.id).put("version",core.version).put("commit",core.commit)
            .put("game",game.id).put("system",game.systemId).put("title",game.title.take(200)).put("uri",game.uri).put("extension",extension(game))
            .put("raHash",game.raHash).put("raConsole",org.retros.console.model.Systems.byId(game.systemId).raId ?: 0).put("media",org.retros.console.library.GameMedia.encode(references)).put("contentRoot",game.root).put("contentRelativePath",game.relativePath)
            .put("theme",theme.json()).put("scale",org.retros.console.display.interfaceScale(values))
            .put("display",NativeDisplayPreferences.fromSettings(values,context.packageName,
                org.retros.console.display.DisplayRouting.outputs(context).map {it.key}).json())
            .put("options",JSONObject(coreOptions(core,game,values)))
            .put("capture_screenshot",values["capture_screenshot"] ?: "109,103").put("capture_video",values["capture_video"] ?: "109,105")
            .put("diagnostics",NativeDiagnostics.enabled(values))
            .put("hostLayers",JSONObject().apply {hostLayers(core,game,values).forEach {(layer,patch)->put(layer.name,HostSettingsLayers.encodePatch(patch))}})
            .put("confirm",controller.confirm).put("back",controller.back).put("menu",controller.menu)
            .put("previous",controller.previous).put("next",controller.next)
            .put("combo",org.json.JSONArray(controller.combo.toList()))
        values["native.resume"]?.let {require(it.length<=4096);snapshot.put("resume",it)}
        snapshot.put("system",game.systemId)
        require(snapshot.toString().length<=131072) {"Native launch settings are too large."}
        return Intent(context,NativeGameActivity::class.java).putExtra("native_session",snapshot.toString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

class NativeExecutionProvider(private val context: Context,private val coreId: String): GameExecutionProvider {
    private fun core()=NativeRuntime.manifest(context).cores.first {it.id==coreId}
    private fun hasRequiredGraphics(context: Context) = coreId != "cemu" ||
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x401000)
    override val descriptor get()=ExecutionDescriptor("native:$coreId","RetrOS · ${core().displayName}",ExecutionMode.EMULATED,core().upstream.url,true)
    override fun supports(game: Game)=game.systemId in core().systems &&
        when(coreId) { "cps2" -> game.dingooCps2; "mame" -> !game.dingooCps2; else -> true }
    override fun availability(context: Context,game: Game)=availability(context,game,emptyMap())
    override fun availability(context: Context,game: Game,options: Map<String,String>): ExecutionAvailability = try {
        val manifest=NativeRuntime.manifest(context);val scan=CorePackageInspector.inspect(context,manifest)
        val state=options[NativeRuntime.PROVISION_KEY]?.let(CoreProvisionState::parse) ?: CoreProvisionState.empty()
        val pin=state.entries[coreId]?.active
        val item=manifest.cores.firstOrNull {it.id==coreId && (pin==null || CoreVersionPin.of(it)==pin)}
        val version=pin?.version ?: scan.installed[coreId]?.version ?: core().version
        val extension=game.contentFormat.ifBlank { NativeRuntime.extension(game) }
        val result=CoreCatalog(manifest,NativeRuntime.HOST_VERSION,scan.installed,state.entries.mapValues {it.value.active},scan.candidates,state.entries.filterValues {!it.enabled}.keys)
            .select(CoreRequest(game.systemId,NativeRuntime.requestExtension(item,extension),Build.SUPPORTED_ABIS.first(),gameOverride=coreId,deviceId=NativeRuntime.deviceId(),androidApi=Build.VERSION.SDK_INT))
        val firmware=(result as? CoreSelection.Selected)?.core?.let {NativeFirmwarePolicy.required(it,NativeRuntime.coreOptions(it,game,options),extension) { name -> java.io.File(context.filesDir,"native-firmware/$name").isFile }}?.firstOrNull {required->
            val file=java.io.File(context.filesDir,"native-firmware/${required.filename}")
            !file.isFile || file.length() !in 1..8*1024*1024L || (required.sizeBytes!=null && file.length()!=required.sizeBytes.toLong()) || (required.sha256!=null && !required.acceptsHash(digest(file.readBytes())))
        }
        val graphicsReady=hasRequiredGraphics(context)
        val ready=result is CoreSelection.Selected && result.readyToLaunch && graphicsReady && firmware==null
        val detail=when {result is CoreSelection.Rejected->result.message;!graphicsReady->"Wii U requires a Vulkan 1.1 GPU";firmware!=null->"Needs ${firmware.filename} · Emulation → Storage & BIOS";else->"Built-in core · experimental"}
        ExecutionAvailability(descriptor,scan.candidates.any {it.core.id==coreId && Build.SUPPORTED_ABIS.first() in it.packaged.abis},version,ready,detail)
    }catch(_: Exception){ExecutionAvailability(descriptor,false,"",false,"Check the saved core selection in Emulation settings.")}
    override suspend fun launch(activity: Activity,request: GameLaunchRequest): LaunchResult {
        return try {
            val item=withContext(Dispatchers.IO) {
                val manifest=NativeRuntime.manifest(context);val scan=CorePackageInspector.inspect(context,manifest)
                val state=request.options[NativeRuntime.PROVISION_KEY]?.let(CoreProvisionState::parse) ?: CoreProvisionState.empty()
                val selected=state.entries[coreId]
                require(selected?.enabled!=false) {"Enable this core in Emulation settings first."}
                require(hasRequiredGraphics(context)) {"Wii U requires a Vulkan 1.1 GPU."}
                val candidate=manifest.cores.first {it.id==coreId}
                val resume=request.options["native.resume"]?.let {raw ->
                    require(raw.length<=4096)
                    val stateRequest=JSONObject(raw)
                    require(stateRequest.getString("core")==coreId)
                    manifest.cores.single {it.id==coreId && it.version==stateRequest.getString("version") && it.commit==stateRequest.getString("commit")}
                }
                val extension=request.game.contentFormat.ifBlank { NativeRuntime.extension(request.game) }
                val query=CoreRequest(request.game.systemId,NativeRuntime.requestExtension(candidate,extension),Build.SUPPORTED_ABIS.first(),gameOverride=coreId,deviceId=NativeRuntime.deviceId(),androidApi=Build.VERSION.SDK_INT)
                val result=CoreCatalog(manifest,NativeRuntime.HOST_VERSION,scan.installed,
                    pins=state.entries.mapValues {it.value.active}+(resume?.let {mapOf(coreId to CoreVersionPin.of(it))} ?: emptyMap()),packagedVersions=scan.candidates,
                    disabled=state.entries.filterValues {!it.enabled}.keys).select(query)
                require(result is CoreSelection.Selected && result.readyToLaunch) {(result as? CoreSelection.Rejected)?.message ?: "This core is not packaged for the device."}
                result.core
            }
            withContext(Dispatchers.Main) {
                val theme=request.options["native.theme"]?.let(ThemeSpec::parse) ?: ThemeSpec()
                val intent=NativeRuntime.sessionIntent(activity,item,request.game,theme,request.options)
                // Native sessions own their input; no foreign-emulator accessibility shortcut is armed.
                org.retros.console.input.ReturnSession.clear()
                NativeRuntime.dispatch(activity,intent,request.options)
                LaunchResult.Dispatched("RetrOS · ${item.displayName}")
            }
        }catch(e: kotlinx.coroutines.CancellationException){throw e}
        catch(e: Exception){LaunchResult.Failure(if(e is IllegalArgumentException)e.message ?: "Check Emulation settings." else "The native session could not open. Check its core and storage setup.")}
    }
}
