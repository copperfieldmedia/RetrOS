package org.retros.console
import android.app.Application
import androidx.room.Room
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.retros.console.data.*
import org.retros.console.device.DeviceCapabilities
import org.retros.console.emulator.EmulatorRegistry
import org.retros.console.library.SafScanner
import org.retros.console.online.*
class RetrosApplication: Application() {
    var startupFailed=false;private set
    val externalDisplays by lazy {org.retros.console.display.ExternalDisplayManager(this,org.koin.core.context.GlobalContext.get().get<SettingsRepository>())}
    override fun onCreate() { super.onCreate()
        val process=if(android.os.Build.VERSION.SDK_INT>=28)getProcessName() else getSystemService(android.app.ActivityManager::class.java).runningAppProcesses?.firstOrNull {it.pid==android.os.Process.myPid()}?.processName
        if(android.os.Build.VERSION.SDK_INT>=28 && process=="$packageName:emulation")android.webkit.WebView.setDataDirectorySuffix("game-guides")
        if(process=="$packageName:recovery" || process=="$packageName:emulation")return
        kotlin.concurrent.thread(name="RetrOS firmware setup",isDaemon=true) {
            val supplies=org.retros.console.emulation.runtime.NativeSupplies
            runCatching {supplies.prepare(this)}.onFailure { android.util.Log.w("RetrOS","Native firmware setup needs attention.",it) }
            if(!supplies.patchFile(this).exists())runCatching {supplies.recommendedPatches(this)}
        }
        org.retros.console.device.CrashJournal.install(this)
        try {org.retros.console.input.ControllerBindings.init(this); startKoin { androidContext(this@RetrosApplication); modules(module {
        single { Room.databaseBuilder(get(),RetrosDatabase::class.java,"retros.db").addMigrations(RetrosDatabase.MIGRATION_1_2,RetrosDatabase.MIGRATION_2_3,RetrosDatabase.MIGRATION_3_4).build() }
        single { LibraryRepository(get()) }; single { SettingsRepository(get()) }; single { CredentialVault(get()) }
        single { SafScanner(get(),get()) }; single { org.retros.console.library.LibraryMonitor(get(),get(),get()) }; single { org.retros.console.library.LibraryFiles(get(),get(),get()) }; single { EmulatorRegistry(get()) }; single { DeviceCapabilities(get()) }
        single { WebTransport(get()) }; single { OnlineServices(get<WebTransport>(),get<CredentialVault>()) }
        single { AchievementCache(get<CredentialVault>()) }
        single { BatchArtwork(LibraryScrapeBackend(get(),get(),get(),get()),FileScrapeCheckpoint(java.io.File(androidContext().filesDir,"artwork-batch.json"))) }
        single { org.retros.console.transfer.ConsoleManagement(get(),get(),get(),get(),get(),get(),get(),get(),get()) }
        single { org.retros.console.transfer.TransferServer(get(),get(),get(),get()) }
        single { org.retros.console.execution.ExecutionRegistry(get(),get()) }
    }) } }catch(_: Exception){startupFailed=true}
    }
}
