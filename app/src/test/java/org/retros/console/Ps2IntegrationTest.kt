package org.retros.console

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.*
import org.retros.console.execution.*
import org.retros.console.model.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
class Ps2IntegrationTest {
    @Test fun netherTargetsExpectedActivityAndPreservesEncodedDocumentWithReadOnlyGrant() {
        val uri="content://com.android.externalstorage.documents/tree/primary%3AGames/document/primary%3AGames%2FRace%20%26%20Crash%20%231.iso"
        val provider=ProviderCatalog.all.single {it.id=="nethersx2"}
        val intent=LaunchContracts.intent(provider,Game("ps2-test","Race & Crash #1","ps2",uri=uri),emptyMap())
        assertEquals(Intent.ACTION_MAIN,intent.action)
        assertEquals("xyz.aethersx2.android/xyz.aethersx2.android.EmulationActivity",intent.component!!.flattenToString())
        assertEquals(uri,intent.getStringExtra("bootPath"))
        assertEquals(uri,intent.clipData!!.getItemAt(0).uri.toString())
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,intent.flags)
        assertNull(intent.data)
        assertFalse(intent.hasExtra("LIBRETRO"))
        assertFalse(intent.hasExtra("saveStatePath"))
        assertThrows(IllegalArgumentException::class.java) {
            LaunchContracts.intent(provider,Game("psp-test","Other platform","psp",uri=uri),emptyMap())
        }
    }

    @Test fun sharedDiscFormatsNeedAnExplicitSystemAndPs2HasCorrectOnlineMappings() {
        for(extension in listOf("iso","bin","chd","cso","elf")) {
            assertEquals("unknown",Systems.detect("Game.$extension"))
            assertEquals("ps2",Systems.detect("Game.$extension","ps2"))
        }
        assertEquals("psp",Systems.detect("Handheld.cso","psp"))
        assertEquals(58,Systems.byId("ps2").screenScraperId)
        assertEquals(21,Systems.byId("ps2").raId)
        assertNull(Systems.byId("ps2").core)
    }

    @Test fun installedNetherIsOneEmulatedProviderWithNoRetroArchPs2Fallback() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val registry=ExecutionRegistry(context,EmulatorRegistry(context))
        val game=Game("ps2-test","PS2 game","ps2")
        assertTrue(registry.choices(game).none {it.installed})
        for(name in listOf("com.retroarch","xyz.aethersx2.android")) {
            shadowOf(context.packageManager).installPackage(PackageInfo().apply {
                packageName=name;versionName="fixture"
                applicationInfo=ApplicationInfo().apply {packageName=name;enabled=true}
            })
        }
        val choices=registry.choices(game)
        val choice=choices.single {it.provider.id=="nethersx2"}
        assertTrue(choices.none {it.provider.id.startsWith("retroarch")})
        assertEquals(1,choices.count {it.provider.id=="native:play"})
        assertEquals("nethersx2",choice.provider.id)
        assertTrue(choice.installed)
        assertEquals(ExecutionMode.EMULATED,choice.provider.mode)
        assertEquals(1,ProviderCatalog.all.count {it.packageName=="xyz.aethersx2.android"})
    }
}
