package org.retros.console.emulator

import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import org.retros.console.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class EmulatorProvider(val id: String,val name: String,val packageName: String,val systems: Set<String>,val website: String,val contract: String,val downloadUrl: String?=null,val downloadVersion: String="")
data class ProviderAvailability(val provider: EmulatorProvider,val installed: Boolean,val version: String="")
sealed interface LaunchResult {
    data class Dispatched(val emulator: String): LaunchResult
    data object Simulated: LaunchResult
    data class Failure(val message: String): LaunchResult
    data class SetupRequired(val providerId: String): LaunchResult
}
object ProviderCatalog {
    private val retroSystems=Systems.all.filter { it.core != null }.map { it.id }.toSet()
    val all=listOf(
        // Pin reviewed releases rather than silently following nightly builds.
        EmulatorProvider("retroarch","RetroArch","com.retroarch",retroSystems,"https://www.retroarch.com/?page=platforms","ROM + full LIBRETRO path; emulator must have its own storage permission","https://buildbot.libretro.com/stable/1.22.2/android/RetroArch.apk","1.22.2"),
        EmulatorProvider("retroarch64","RetroArch 64-bit","com.retroarch.aarch64",retroSystems,"https://www.retroarch.com/?page=platforms","ROM + full LIBRETRO path; emulator must have its own storage permission","https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_aarch64.apk","1.22.2"),
        EmulatorProvider("retroarch32","RetroArch 32-bit","com.retroarch.ra32",retroSystems,"https://www.retroarch.com/?page=platforms","ROM + full LIBRETRO path; emulator must have its own storage permission","https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_ra32.apk","1.22.2"),
        EmulatorProvider("ppsspp","PPSSPP","org.ppsspp.ppsspp",setOf("psp"),"https://www.ppsspp.org/download/","ACTION_VIEW; document URI; read grant; PPSSPP 1.15.3+","https://www.ppsspp.org/files/1_20_4/ppsspp.apk","1.20.4"),
        EmulatorProvider("ppssppgold","PPSSPP Gold","org.ppsspp.ppssppgold",setOf("psp"),"https://www.ppsspp.org/","ACTION_VIEW; document URI; read grant; PPSSPP 1.15.3+"),
        EmulatorProvider("dolphin","Dolphin","org.dolphinemu.dolphinemu",setOf("gamecube","wii"),"https://dolphin-emu.org/download/","MainActivity AutoStartFile; verify installed version","https://dl.dolphin-emu.org/releases/2609b/dolphin-2609b.apk","2609b"),
        EmulatorProvider("nethersx2","NetherSX2 / AetherSX2","xyz.aethersx2.android",setOf("ps2"),"https://github.com/Trixarian/NetherSX2-patch","NetherSX2 2.1: EmulationActivity bootPath document URI; BIOS setup required. Other AetherSX2 versions need launcher support.","https://github.com/Trixarian/NetherSX2-patch/releases/download/2.1/NetherSX2-v2.1-4248.apk","2.1")
    // Prefer a dedicated runtime when installed; an installed RetroArch package
    // does not establish that its optional core for this system is installed.
    ).sortedBy { if(it.id.startsWith("retroarch")) 1 else 0 }
}
object LaunchContracts {
    fun externalPath(uri: Uri): String? {
        if(uri.scheme != "content" || uri.authority != "com.android.externalstorage.documents") return null
        val id=runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val volume=id.substringBefore(':'); val relative=id.substringAfter(':',"")
        if(relative.isBlank() || relative.split('/').any { it == ".." || it == "." } || '\\' in relative) return null
        return when { volume == "home" -> "/storage/emulated/0/Documents/$relative"; volume == "primary" -> "/storage/emulated/0/$relative"; Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}").matches(volume) -> "/storage/$volume/$relative"; else -> null }
    }
    fun intent(provider: EmulatorProvider,game: Game,options: Map<String,String>,emulatorDataDir: String="/data/data/${provider.packageName}",emulatorApk: String=""): Intent {
        require(game.systemId in provider.systems) { "This emulator does not support the selected system." }
        val uri=Uri.parse(game.uri)
        val intent=when {
            provider.id.startsWith("retroarch") -> {
                val path=externalPath(uri)?.replace("/storage/emulated/0/",android.os.Environment.getExternalStorageDirectory().absolutePath+"/") ?: throw IllegalArgumentException("RetroArch needs a local shared-storage path. Use a folder on internal storage or SD card, or choose a URI-capable emulator.")
                val core=options["core_${game.systemId}"].orEmpty().ifBlank { Systems.byId(game.systemId).core.orEmpty() }
                require(Regex("[A-Za-z0-9_]+|/data/(?:data|user/[0-9]+)/[A-Za-z0-9._]+/cores/[A-Za-z0-9_.]+\\.so").matches(core)) { "Choose a valid installed RetroArch core." }
                val corePath=RetroArchCores.corePath(game,options,emulatorDataDir)
                val storage=android.os.Environment.getExternalStorageDirectory().absolutePath
                val external="$storage/Android/data/${provider.packageName}/files"
                // Stable 1.22.2's own MainMenuActivity supplies these values.
                // Newer upstream docs describe automatic defaults, but those
                // fallbacks are not present in this installed release.
                Intent(Intent.ACTION_MAIN).setComponent(ComponentName(provider.packageName,"com.retroarch.browser.retroactivity.RetroActivityFuture"))
                    .putExtra("ROM",path).putExtra("LIBRETRO",corePath).putExtra("CONFIGFILE","$external/retroarch.cfg")
                    .putExtra("DATADIR",emulatorDataDir).putExtra("EXTERNAL",external).putExtra("SDCARD",storage)
                    .also {if(emulatorApk.isNotBlank())it.putExtra("APK",emulatorApk)}
            }
            provider.id.startsWith("ppsspp") -> {
                // Stable 1.20.4's warm runtime treats Args as a filename, while
                // data + Args ignores Args. The URI contract works cold or warm.
                // Return through its pause menu, then Exit from the main menu.
                Intent(Intent.ACTION_VIEW).setComponent(ComponentName(provider.packageName,"org.ppsspp.ppsspp.PpssppActivity"))
                    .setData(uri)
            }
            provider.id == "dolphin" -> Intent(Intent.ACTION_MAIN).setComponent(ComponentName(provider.packageName,"org.dolphinemu.dolphinemu.ui.main.MainActivity")).setData(uri).putExtra("AutoStartFile",game.uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            provider.id == "nethersx2" -> {
                // Stable NetherSX2 2.1 exports this activity and reads bootPath
                // in onCreate. Keep the document URI intact; ClipData below
                // carries its read grant. Use a fresh activity on each launch.
                Intent(Intent.ACTION_MAIN).setComponent(ComponentName(provider.packageName,"xyz.aethersx2.android.EmulationActivity"))
                    .putExtra("bootPath",game.uri)
            }
            else -> throw IllegalArgumentException("This launch contract is not supported.")
        }
        if(uri.scheme == "content") { intent.clipData=ClipData.newRawUri("Game",uri); intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        return intent
    }
}
class EmulatorRegistry(private val context: Context,val cores: RetroArchCores=RetroArchCores(context)) {
    private val controllers=RetroArchControllers(context)
    fun availability()=ProviderCatalog.all.map { p ->
        val info=runCatching { context.packageManager.getPackageInfo(p.packageName,0) }.getOrNull()
        ProviderAvailability(p,info != null,info?.versionName.orEmpty())
    }
    suspend fun launch(activity: android.app.Activity,game: Game,providerId: String,options: Map<String,String>): LaunchResult = withContext(Dispatchers.IO) {
        if(game.demo) return@withContext LaunchResult.Simulated
        if(game.missing) return@withContext LaunchResult.Failure("The game is missing. Reconnect storage and rescan your library.")
        val p=ProviderCatalog.all.find { it.id == providerId } ?: return@withContext LaunchResult.Failure("Choose an emulator for this game.")
        if(availability().none { it.provider.id == p.id && it.installed }) return@withContext LaunchResult.Failure("${p.name} is not installed. Install it from its official website, then refresh Emulators.")
        try {
            context.contentResolver.openFileDescriptor(Uri.parse(game.uri),"r")?.use { } ?: return@withContext LaunchResult.Failure("Storage access has expired. Re-select the library folder.")
            val application=context.packageManager.getApplicationInfo(p.packageName,0)
            if(p.id.startsWith("retroarch") && !cores.ensure(p,game,options,application)) return@withContext LaunchResult.SetupRequired(p.id)
            val current=context.packageManager.getApplicationInfo(p.packageName,0)
            require(current.dataDir==application.dataDir && current.sourceDir==application.sourceDir && current.nativeLibraryDir==application.nativeLibraryDir) {"The emulator changed during preparation. Press Play again."}
            val intent=LaunchContracts.intent(p,game,options,current.dataDir,current.sourceDir)
            fun needsTimingFallback()=RetroArchDisplayTiming.required(options,p.packageName,
                activity.window.decorView.display?.displayId ?: 0,org.retros.console.display.DisplayRouting.outputs(activity))
            val lowRefresh=p.id.startsWith("retroarch") && withContext(Dispatchers.Main) {needsTimingFallback()}
            val controllerProfile=if(p.id.startsWith("retroarch"))controllers.prepare(p,options,current,lowRefresh) else null
            controllerProfile?.let {intent.putExtra("CONFIGFILE",it)}
            val activityInfo=context.packageManager.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
                ?: return@withContext LaunchResult.Failure("This installed emulator version does not expose the expected launch activity.")
            if(!activityInfo.exported) return@withContext LaunchResult.Failure("This emulator does not permit external launching.")
            withContext(Dispatchers.Main) {
                require(!activity.isFinishing && !activity.isDestroyed && ((activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)!=false)) {"Return to RetrOS and press Play again."}
                require(!p.id.startsWith("retroarch") || needsTimingFallback()==lowRefresh) {"The display changed while preparing this game. Press Play again."}
                org.retros.console.input.ReturnSession.launch(activity,intent,options)
                val controls=org.retros.console.input.ControllerBindings.config.value
                if(p.id.startsWith("retroarch") && controllerProfile==null && controls.returnEnabled && org.retros.console.input.RetroArchInputPolicy.nativeExit(controls.retroArchReturn)) {
                    android.widget.Toast.makeText(activity,"Native exit is not configured. Enable automatic setup for RetroArch 1.22.2 and link its cores folder, or use RetroArch's Quit menu.",android.widget.Toast.LENGTH_LONG).show()
                }
            }
            LaunchResult.Dispatched(p.name)
        } catch(e: kotlinx.coroutines.CancellationException) {throw e}
        catch(e: org.retros.console.display.DisplayLaunchException) { LaunchResult.Failure(e.message.orEmpty()) }
        catch(e: SecurityException) { LaunchResult.Failure("Permission denied. Grant the emulator access to your games and re-select the folder in RetrOS.") }
        catch(e: IllegalArgumentException) { LaunchResult.Failure(e.message ?: "Unsupported launch configuration.") }
        catch(e: Exception) { LaunchResult.Failure("The emulator could not be opened. Check its installation, core and storage permissions.") }
    }
}
