package org.retros.console.execution

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.content.pm.PackageManager
import kotlinx.coroutines.*
import org.retros.console.emulator.*
import org.retros.console.model.Game

enum class ExecutionMode(val label: String) { EMULATED("Console emulation"),NATIVE("Native Android"),TRANSLATED("Local PC translation"),STREAMING("Remote streaming") }
data class ExecutionDescriptor(val id: String,val name: String,val mode: ExecutionMode,val website: String,val directLaunch: Boolean,val managesDownloads: Boolean=false,val controllerProfiles: Boolean=false,val compatibilityProfiles: Boolean=false)
data class ExecutionAvailability(val provider: ExecutionDescriptor,val installed: Boolean,val version: String="",val ready: Boolean=installed,val detail: String="")
data class GameLaunchRequest(val game: Game,val options: Map<String,String> = emptyMap(),val controllerProfileId: String="runtime-default",val compatibilityProfileId: String?=null)

/** Providers own their platform/launch contract; the frontend only renders descriptors/results.
 * Adding a provider never requires adding a branch to a screen or a library repository. */
interface GameExecutionProvider {
    val descriptor: ExecutionDescriptor
    fun supports(game: Game): Boolean
    fun availability(context: Context,game: Game): ExecutionAvailability
    fun availability(context: Context,game: Game,options: Map<String,String>): ExecutionAvailability=availability(context,game)
    suspend fun launch(activity: Activity,request: GameLaunchRequest): LaunchResult
}

class RetroExecutionProvider(private val provider: EmulatorProvider,private val registry: EmulatorRegistry): GameExecutionProvider {
    override val descriptor=ExecutionDescriptor(provider.id,provider.name,ExecutionMode.EMULATED,provider.website,true)
    override fun supports(game: Game)=game.systemId in provider.systems && !game.dingooCps2
    override fun availability(context: Context,game: Game): ExecutionAvailability {val a=registry.availability().first {it.provider.id==provider.id};return ExecutionAvailability(descriptor,a.installed,a.version)}
    override suspend fun launch(activity: Activity,request: GameLaunchRequest)=registry.launch(activity,request.game,provider.id,request.options)
}

object ExternalContracts {
    fun supportsGameNative(context: Context): Boolean = context.packageManager.queryIntentActivities(Intent("app.gamenative.LAUNCH_GAME").setPackage("app.gamenative").addCategory(Intent.CATEGORY_DEFAULT),PackageManager.MATCH_DEFAULT_ONLY).any {it.activityInfo.exported && it.activityInfo.packageName=="app.gamenative" && it.activityInfo.name=="app.gamenative.MainActivity"}
    fun gameNative(appId: String): Intent {
        val id=appId.toIntOrNull();require(id!=null && id>0) {"Choose a valid Steam game."}
        return Intent("app.gamenative.LAUNCH_GAME").setComponent(ComponentName("app.gamenative","app.gamenative.MainActivity")).putExtra("app_id",id).putExtra("game_source","STEAM")
    }
    fun nativePackage(game: Game): String {
        val uri=Uri.parse(game.uri);require(uri.scheme=="android-app" && Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+").matches(uri.host.orEmpty())) {"Choose an installed Android application."};return uri.host!!
    }
}
class AndroidExecutionProvider: GameExecutionProvider {
    override val descriptor=ExecutionDescriptor("android","Android app",ExecutionMode.NATIVE,"https://developer.android.com/",true)
    override fun supports(game: Game)=game.systemId=="android"
    override fun availability(context: Context,game: Game): ExecutionAvailability {val info=runCatching {context.packageManager.getPackageInfo(ExternalContracts.nativePackage(game),0)}.getOrNull();return ExecutionAvailability(descriptor,info!=null,info?.versionName.orEmpty())}
    override suspend fun launch(activity: Activity,request: GameLaunchRequest): LaunchResult=withContext(Dispatchers.Main) {
        try {val intent=activity.packageManager.getLaunchIntentForPackage(ExternalContracts.nativePackage(request.game)) ?: return@withContext LaunchResult.Failure("This Android app is unavailable or has no launchable activity.");org.retros.console.input.ReturnSession.launch(activity,intent,request.options);LaunchResult.Dispatched(request.game.title)}catch(e: org.retros.console.display.DisplayLaunchException){LaunchResult.Failure(e.message.orEmpty())}catch(_: Exception){LaunchResult.Failure("The Android app could not be opened. Check its installation.")}
    }
}
class GameNativeExecutionProvider: GameExecutionProvider {
    override val descriptor=ExecutionDescriptor("gamenative","GameNative",ExecutionMode.TRANSLATED,"https://gamenative.app/",true,true)
    override fun supports(game: Game)=game.systemId=="pc" && Uri.parse(game.uri).scheme=="steam"
    override fun availability(context: Context,game: Game): ExecutionAvailability {val info=runCatching {context.packageManager.getPackageInfo("app.gamenative",0)}.getOrNull();return ExecutionAvailability(descriptor,info!=null,info?.versionName.orEmpty())}
    override suspend fun launch(activity: Activity,request: GameLaunchRequest): LaunchResult=withContext(Dispatchers.Main) {
        if("arm64-v8a" !in Build.SUPPORTED_ABIS)return@withContext LaunchResult.Failure("This PC runtime requires an ARM64 Android device. Compatibility remains device and game specific.")
        try {if(!ExternalContracts.supportsGameNative(activity))return@withContext LaunchResult.Failure("This GameNative version has no supported direct game launch interface. Open its manager in Settings → PC & Android games to install or update it.");val intent=ExternalContracts.gameNative(Uri.parse(request.game.uri).lastPathSegment.orEmpty());org.retros.console.input.ReturnSession.launch(activity,intent,request.options);LaunchResult.Dispatched("GameNative")}
        catch(e: org.retros.console.display.DisplayLaunchException){LaunchResult.Failure(e.message.orEmpty())}
        catch(_: Exception){LaunchResult.Failure("GameNative could not open this game. Check runtime version, installation and account access.")}
    }
}

data class RuntimeManager(val id: String,val name: String,val packageName: String,val website: String,val description: String)
class ExecutionRegistry(private val context: Context,retro: EmulatorRegistry,extra: List<GameExecutionProvider> = emptyList(),extraManagers: List<RuntimeManager> = emptyList()) {
    val managers=listOf(
        RuntimeManager("gamenative","GameNative","app.gamenative","https://gamenative.app/","External Steam client and PC runtime. Authenticate, download and configure games there. Direct launch requires a compatible app version and ARM64; device performance remains unverified."),
        RuntimeManager("winlator","Winlator","com.winlator","https://github.com/brunodev85/winlator","External runtime manager. Direct game launching requires a verified public adapter for the installed version.")
    )+extraManagers
    suspend fun openManager(activity: Activity,id: String): LaunchResult=withContext(Dispatchers.Main) {
        val manager=managers.find {it.id==id} ?: return@withContext LaunchResult.Failure("Unknown runtime manager.")
        try {val intent=activity.packageManager.getLaunchIntentForPackage(manager.packageName) ?: return@withContext LaunchResult.Failure("Install ${manager.name} from its official source first.");activity.startActivity(intent);LaunchResult.Dispatched(manager.name)}catch(_: Exception){LaunchResult.Failure("The runtime manager could not be opened.")}
    }
    private val providers=org.retros.console.emulation.runtime.NativeRuntime.providers(context)+ProviderCatalog.all.map {RetroExecutionProvider(it,retro)}+listOf(AndroidExecutionProvider(),GameNativeExecutionProvider())+extra
    init {require(providers.map {it.descriptor.id}.distinct().size==providers.size)}
    fun choices(game: Game,options: Map<String,String> = emptyMap())=providers.filter {it.supports(game)}.map {it.availability(context,game,options)}
    suspend fun launch(activity: Activity,request: GameLaunchRequest,providerId: String): LaunchResult {
        if(request.game.demo)return LaunchResult.Simulated
        if(request.game.systemId=="pc" && request.options["pc_enabled"]!="true")return LaunchResult.Failure("Enable the optional PC subsystem in Settings → PC & Android games.")
        val provider=providers.find {it.descriptor.id==providerId && it.supports(request.game)} ?: return LaunchResult.Failure("Choose a compatible execution provider for this game.")
        if((request.controllerProfileId!="runtime-default" && !provider.descriptor.controllerProfiles) || (request.compatibilityProfileId!=null && !provider.descriptor.compatibilityProfiles))return LaunchResult.Failure("This adapter does not apply custom runtime profiles yet. Configure controls and performance in the external runtime, then use its default profile.")
        return provider.launch(activity,request)
    }
    fun installedApps(): List<Pair<String,String>> = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0).filter {it.activityInfo.packageName!=context.packageName}.map {it.activityInfo.packageName to it.loadLabel(context.packageManager).toString()}.distinctBy {it.first}.sortedBy {it.second.lowercase()}
}

data class CompatibilityProfile(
    val schema: Int=1,val id: String,val gameId: String,val deviceModel: String,val abi: String,
    val gpu: String="unknown",val driver: String="unknown",val providerId: String,val providerVersion: String,
    val wineVersion: String="unknown",val translatorVersion: String="unknown",val graphicsVersion: String="unknown",
    val resolution: String="runtime-default",val controllerProfileId: String="runtime-default",
    val outcome: String="unverified",val averageFps: Double?=null,val evidence: String="",val observedAt: String=""
)
