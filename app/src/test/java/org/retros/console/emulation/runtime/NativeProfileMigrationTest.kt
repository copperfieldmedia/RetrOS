package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.retros.console.frontend.parseNativeProfile
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NativeProfileMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun core(id: String) = NativeRuntime.manifest(context).cores.first { it.id == id }
    private fun profile(vararg values: Pair<String, String>) = JSONObject().put("schema", 1)
        .put("values", JSONObject(values.toMap())).toString()

    @Test fun retiredSecondPortSettingDoesNotBreakLaunchOrEraseOtherOverrides() {
        val core = core("blastem")
        val game = Game("profile-migration", "Test game", "megadrive", "content://fixture/test.md", relativePath = "test.md")
        for (retiredValue in listOf("gamepad6.2", "gamepad3.2", "none")) {
            val raw = profile("blastem_io_2" to retiredValue, "blastem_io_1" to "gamepad3.1", "blastem_region" to "E")
            val values = mapOf(NativeRuntime.profileKey(core.id, CoreSettingsLayer.GAME, game.id) to raw)
            val effective = NativeRuntime.coreOptions(core, game, values)
            assertEquals("none",effective["blastem_io_2"])
            assertEquals("gamepad3.1", effective["blastem_io_1"])
            assertEquals("E", effective["blastem_region"])
            assertEquals("off", effective["blastem_force_region"])
            assertEquals(mapOf("blastem_io_1" to "gamepad3.1", "blastem_region" to "E"), parseNativeProfile(raw, core.coreOptions))
            assertEquals(raw, values.values.single())
        }
    }

    @Test fun migrationDoesNotAcceptArbitraryUnknownOrMalformedOverrides() {
        val core = core("blastem")
        for (raw in listOf(profile("blastem_io_2" to "invalid"), profile("blastem_io_3" to "none"),
            profile("blastem_io_2" to "none", "blastem_region" to "invalid"))) {
            assertThrows(IllegalArgumentException::class.java) { NativeRuntime.profileValues(raw, core.coreOptions) }
            assertThrows(IllegalArgumentException::class.java) { parseNativeProfile(raw, core.coreOptions) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeRuntime.profileValues(profile("blastem_io_2" to "none"), core("sameboy").coreOptions)
        }
        assertTrue(core.coreOptions.byKey.getValue("blastem_io_2").unavailableReason.isNotBlank())
    }
}
