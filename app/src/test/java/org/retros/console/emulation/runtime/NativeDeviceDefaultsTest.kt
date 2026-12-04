package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulation.catalog.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class NativeDeviceDefaultsTest {
    private val cores get()=NativeRuntime.manifest(ApplicationProvider.getApplicationContext<Context>()).cores
    private val device="OPPO/CPH2025"
    private fun profile(key:String,value:String)=JSONObject().put("schema",1)
        .put("values",JSONObject().put(key,value)).toString()

    @Test fun everyPackagedCoreAndRollbackAcceptsItsEntireDeviceProfile() {
        assertEquals(cores.map {it.id}.toSet(),NativeDeviceDefaults.profiles.keys)
        for(core in cores) {
            val expected=NativeDeviceDefaults.profiles.getValue(core.id)
            assertEquals(core.id,expected,NativeDeviceDefaults.values(core,"oppo/cph2025"))
            assertTrue(NativeDeviceDefaults.values(core,"OPPO/CPH2023").isEmpty())
            assertTrue(NativeDeviceDefaults.values(core,"another/CPH2025").isEmpty())
            val resolved=NativeRuntime.resolvedOptions(core,core.systems.first(),null,emptyMap(),device)
            for((key,value) in expected) {
                assertEquals(value,resolved.getValue(key).value)
                assertFalse(resolved.getValue(key).schemaDefault)
            }
        }
    }

    @Test fun wiiuPortableProfileFollowsTheTabletAndKeepsResolutionOverrides() {
        val cemu=cores.single { it.id=="cemu" }
        val tablet="Teclast/M40 Pro_EEA"
        val pack="cemu_zgp_dd87e69818aaab4c"
        val resolution="cemu_internal_resolution"
        val defaults=NativeRuntime.launchOptions(cemu,"wiiu","mario",emptyMap(),tablet)
        assertEquals("0.25x",defaults[resolution])
        assertEquals("enabled",defaults[pack])
        assertEquals("enabled", defaults["cemu_render_ahead"])
        assertEquals("enabled", defaults["cemu_bc1_16bit"])
        assertEquals("disabled",NativeRuntime.launchOptions(cemu,"wiiu","mario",emptyMap(),device)[pack])
        val game=NativeRuntime.profileKey(cemu.id,CoreSettingsLayer.GAME,"mario")
        val overridden=NativeRuntime.launchOptions(cemu,"wiiu","mario",mapOf(game to profile(resolution,"0.5x")),tablet)
        assertEquals("0.5x",overridden[resolution])
        val template="@TV_WIDTH@ @TV_HEIGHT@ @PAD_WIDTH@ @PAD_HEIGHT@ @SHADOW@".toByteArray()
        assertEquals("640 360 427 240 0.5",WiiUContent.portableRules(template,overridden[resolution]).decodeToString())
        assertEquals("1280 720 854 480 1.0",WiiUContent.portableRules(template,"native").decodeToString())
    }

    @Test fun nativeN64UsesTheCompiledRecompilerOnOppoAndKeepsUserOverrides() {
        val core=cores.single {it.id=="mupen64plus-next"}
        val key="mupen64plus-cpucore"
        val game=NativeRuntime.profileKey(core.id,CoreSettingsLayer.GAME,"g")
        val local=NativeRuntime.profileKey(core.id,CoreSettingsLayer.DEVICE,device)
        val overrides=mapOf(local to profile(key,"cached_interpreter"),game to profile(key,"pure_interpreter"))
        fun launched(values:Map<String,String>,model:String=device)=NativeRuntime.launchOptions(core,"n64","g",values,model).getValue(key)
        assertEquals("pure_interpreter",launched(overrides))
        assertEquals("cached_interpreter",launched(overrides-game))
        assertEquals("dynamic_recompiler",launched(emptyMap()))
        assertEquals("cached_interpreter",launched(emptyMap(),"Other/model"))
    }

    @Test fun playSelectsDiscPresetsOnOppoAndKeepsManualSettings() {
        val core=cores.single {it.id=="play"}
        val game=NativeRuntime.profileKey(core.id,CoreSettingsLayer.GAME,"ps2-test")
        for((key,standard) in mapOf("play_ee_clock" to "100%", "play_blending" to "Accurate")) {
            fun option(model:String,values:Map<String,String> = emptyMap()) =
                NativeRuntime.launchOptions(core,"ps2","ps2-test",values,model).getValue(key)
            assertEquals("Game preset",option(device))
            assertEquals(standard,option("Other/model"))
            assertEquals(standard,option(device,mapOf(game to profile(key,standard))))
        }
    }

    @Test fun resettingDolphinLeavesGameCompatibilitySettingsInControl() {
        val dolphin=cores.single {it.id=="dolphin"}
        val key="GFX.Settings.InternalResolution"
        val game=NativeRuntime.profileKey(dolphin.id,CoreSettingsLayer.GAME,"gx")
        assertFalse(key in NativeRuntime.launchOptions(dolphin,"gc","gx",emptyMap(),device))
        assertEquals("2",NativeRuntime.launchOptions(dolphin,"gc","gx",mapOf(game to profile(key,"2")),device)[key])
    }
}
