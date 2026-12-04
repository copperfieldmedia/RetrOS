package org.retros.console

import android.content.Intent
import android.os.Environment
import android.provider.DocumentsContract
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.LaunchContracts
import org.retros.console.emulator.ProviderCatalog
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.nio.file.Files
import java.nio.file.Path

/** Inspected RetroArch v1.22.2 sideloaded/global-config defaults, not a proven emulator boot. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], manifest=Config.NONE, application=android.app.Application::class)
class RetroArchLaunchExtrasTest {
    private lateinit var previousStorage: Path
    private lateinit var simulatedUserStorage: Path
    private val storage: String get()=Environment.getExternalStorageDirectory().absolutePath
    private fun game(documentId: String)=Game("fixture", "Synthetic NES fixture", "nes",
        uri=DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", documentId).toString())

    @Before fun prepare() {
        previousStorage=Environment.getExternalStorageDirectory().toPath()
        // A host temporary directory stands in for the platform's current-user storage root.
        // This verifies that no /storage/emulated/0 assumption survives into the Intent.
        simulatedUserStorage=Files.createTempDirectory("retros-current-user-10-")
        ShadowEnvironment.setExternalStorageDirectory(simulatedUserStorage)
    }

    @After fun cleanup() {
        ShadowEnvironment.setExternalStorageDirectory(previousStorage)
        Files.deleteIfExists(simulatedUserStorage)
    }

    @Test fun allRetroarchPackagesReceiveTheirOwnInstalledPathsAndStableInitializationExtras() {
        ProviderCatalog.all.filter {it.id.startsWith("retroarch")}.forEach { provider ->
            val data="/data/user/10/${provider.packageName}"
            val apk="/data/app/fixture-install/${provider.packageName}/base.apk"
            val entry=game("home:RetrOSTransfers/Fixture.nes")
            val intent=LaunchContracts.intent(provider, entry, emptyMap(), data, apk)
            val external="$storage/Android/data/${provider.packageName}/files"
            assertEquals(Intent.ACTION_MAIN, intent.action)
            assertEquals(provider.packageName, intent.component!!.packageName)
            assertEquals("com.retroarch.browser.retroactivity.RetroActivityFuture", intent.component!!.className)
            assertEquals("$storage/Documents/RetrOSTransfers/Fixture.nes", intent.getStringExtra("ROM"))
            assertEquals("$data/cores/fceumm_libretro_android.so", intent.getStringExtra("LIBRETRO"))
            assertEquals("$external/retroarch.cfg", intent.getStringExtra("CONFIGFILE"))
            assertEquals(data, intent.getStringExtra("DATADIR"))
            assertEquals(apk, intent.getStringExtra("APK"))
            assertEquals(external, intent.getStringExtra("EXTERNAL"))
            assertEquals(storage, intent.getStringExtra("SDCARD"))
            assertEquals(entry.uri, intent.clipData!!.getItemAt(0).uri.toString())
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        }
    }

    @Test fun primaryAndHomeAliasesUseCurrentUserStorageButRemovableRomPathStaysOnItsVolume() {
        val provider=ProviderCatalog.all.first {it.id=="retroarch"}
        val expected=mapOf(
            "primary:ROMs/Fixture.nes" to "$storage/ROMs/Fixture.nes",
            "home:RetrOSTransfers/Fixture.nes" to "$storage/Documents/RetrOSTransfers/Fixture.nes",
            "ABCD-1234:ROMs/Fixture.nes" to "/storage/ABCD-1234/ROMs/Fixture.nes"
        )
        expected.forEach { (documentId, rom) ->
            val intent=LaunchContracts.intent(provider, game(documentId), emptyMap(), "/data/user/10/com.retroarch", "/data/app/com.retroarch/base.apk")
            assertEquals(rom, intent.getStringExtra("ROM"))
            assertEquals(storage, intent.getStringExtra("SDCARD"))
            assertEquals("$storage/Android/data/com.retroarch/files", intent.getStringExtra("EXTERNAL"))
            assertEquals("$storage/Android/data/com.retroarch/files/retroarch.cfg", intent.getStringExtra("CONFIGFILE"))
        }
    }

    @Test fun explicitInstalledCorePathIsPreservedAlongsideInitializationDefaults() {
        val provider=ProviderCatalog.all.first {it.id=="retroarch64"}
        val data="/data/user/10/com.retroarch.aarch64"
        val explicitCore="$data/cores/nestopia_libretro_android.so"
        val intent=LaunchContracts.intent(provider, game("primary:ROMs/Fixture.nes"), mapOf("core_nes" to explicitCore), data, "/data/app/fixture/base.apk")
        assertEquals(explicitCore, intent.getStringExtra("LIBRETRO"))
        assertEquals(data, intent.getStringExtra("DATADIR"))
        assertEquals("$storage/Android/data/com.retroarch.aarch64/files/retroarch.cfg", intent.getStringExtra("CONFIGFILE"))
    }

    @Test fun unavailableApkPathIsOmittedRatherThanInventedOrSentEmpty() {
        val provider=ProviderCatalog.all.first {it.id=="retroarch32"}
        val intent=LaunchContracts.intent(provider, game("primary:ROMs/Fixture.nes"), emptyMap(), "/data/user/10/com.retroarch.ra32")
        assertFalse(intent.hasExtra("APK"))
        assertEquals("/data/user/10/com.retroarch.ra32", intent.getStringExtra("DATADIR"))
        assertNotNull(intent.getStringExtra("CONFIGFILE"))
    }
}
