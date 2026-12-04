package org.retros.console.emulation.runtime

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.display.DisplayModeResult
import org.retros.console.display.DisplayModeSpec
import org.retros.console.display.DisplayOutput
import org.retros.console.display.displayIdentity
import org.retros.console.display.displayModeResult
import org.retros.console.model.Game
import org.retros.console.theme.ThemeSpec
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeWindowDisplayModeTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val packageName get() = context.packageName
    private val modes = listOf(DisplayModeSpec(1, 3840, 2160, 30f), DisplayModeSpec(2, 1920, 1080, 60f))
    private val tv = DisplayOutput(11, "TV", displayIdentity("TV", null, modes), modes, 1)
    private val monitor = tv.copy(id = 12, name = "Monitor", key = displayIdentity("Monitor", null, modes))
    private val controllers = mutableListOf<org.robolectric.android.controller.ActivityController<Activity>>()
    private val windows = mutableListOf<NativeWindowDisplayMode>()
    private val addedDisplays = mutableListOf<Int>()

    @After fun cleanup() {
        windows.forEach { it.pause() }
        addedDisplays.forEach { ShadowDisplayManager.removeDisplay(it) }
        controllers.forEach { it.pause().stop().destroy() }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun preferences(values: Map<String, String> = emptyMap()) =
        NativeDisplayPreferences.fromSettings(values, packageName, listOf(tv.key, monitor.key))

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).setup()
        .also { controllers += it }.get()

    private fun window(
        activity: Activity,
        preferences: NativeDisplayPreferences = preferences(),
        actual: () -> Int? = { tv.id },
        outputs: () -> List<DisplayOutput> = { listOf(tv, monitor) }
    ) = NativeWindowDisplayMode(activity, preferences, actual, outputs).also { windows += it }

    @Test fun launchSnapshotCopiesOnlyDisplayPreferencesWithoutChangingCoreOptions() {
        val core = NativeRuntime.manifest(context).cores.first { it.id == "sameboy" }
        val game = Game("display-fixture", "Test game", "gb", "content://fixture/test.gb", relativePath = "test.gb")
        val values = mutableMapOf("display_mode_${tv.key}" to modes[0].key, "unrelated_private_value" to "private fixture")
        val expectedOptions = NativeRuntime.coreOptions(core, game, values)
        val intent = NativeRuntime.sessionIntent(context, core, game, ThemeSpec(), values)
        values["display_mode_${tv.key}"] = "system"
        val snapshot = JSONObject(intent.getStringExtra("native_session")!!)
        val display = snapshot.getJSONObject("display")
        assertEquals(setOf("schema", "enabled", "modes"), display.keys().asSequence().toSet())
        assertFalse(display.toString().contains("private fixture"))
        assertEquals(1, NativeDisplayPreferences.parse(display).modeFor(tv.id, listOf(tv)))
        assertEquals(expectedOptions, snapshot.getJSONObject("options").let { json ->
            json.keys().asSequence().associateWith { json.getString(it) }
        })
    }

    @Test fun snapshotIsBoundedAndPrioritizesConnectedOutputsOverHistoricalDisplays() {
        val values = (0..NativeDisplayPreferences.MAX_OUTPUTS + 5).associate { index ->
            "display_mode_${displayIdentity("Historical $index", null, modes)}" to "system"
        }.toMutableMap()
        values["display_mode_${tv.key}"] = modes[1].key
        values["display_mode_not-a-public-identity"] = "private fixture"
        val encoded = preferences(values).json()
        assertEquals(NativeDisplayPreferences.MAX_OUTPUTS, encoded.getJSONObject("modes").length())
        assertEquals(modes[1].key, encoded.getJSONObject("modes").getString(tv.key))
        assertFalse(encoded.toString().contains("private fixture"))
        assertTrue(encoded.toString().length < 10000)
        values.clear()
        val parsed = NativeDisplayPreferences.parse(encoded)
        encoded.getJSONObject("modes").put(tv.key, "system")
        assertEquals(2, parsed.modeFor(tv.id, listOf(tv)))
    }

    @Test fun globalAndPackageOptOutsMatchGameRoutingWithoutAffectingPhoneMode() {
        val cases = listOf(
            emptyMap<String, String>() to 2,
            mapOf("games_follow_display" to "false") to 0,
            mapOf("emulator_output_$packageName" to "system") to 0,
            mapOf("games_follow_display" to "false", "emulator_output_$packageName" to "external") to 2,
            mapOf("games_follow_display" to "false", "emulator_output_$packageName" to "phone") to 2
        )
        for ((values, expected) in cases) {
            val preference = preferences(values)
            assertEquals(values.toString(), expected, preference.modeFor(tv.id, listOf(tv)))
            // A phone override changes launch routing; a native window actually on the phone
            // must always leave that phone panel's mode to Android.
            assertEquals(0, preference.modeFor(0, listOf(tv)))
        }
    }

    @Test fun legacyMalformedAndOversizedSnapshotsLeaveModeChoiceToAndroid() {
        val valid = preferences().json()
        val oversized = JSONObject().apply {
            repeat(NativeDisplayPreferences.MAX_OUTPUTS + 1) {
                put(displayIdentity("Display $it", null, modes), "auto")
            }
        }
        val malformed = listOf(null, JSONObject(), JSONObject(valid.toString()).put("schema", 2),
            JSONObject(valid.toString()).put("enabled", "true"), JSONObject(valid.toString()).put("extra", 1),
            JSONObject(valid.toString()).put("modes", oversized),
            JSONObject(valid.toString()).put("modes", JSONObject().put(tv.key, 2)),
            JSONObject(valid.toString()).put("modes", JSONObject().put(tv.key, "1".repeat(65))),
            JSONObject(valid.toString()).put("modes", JSONObject().put("invalid", "auto")))
        for (json in malformed) assertEquals(0, NativeDisplayPreferences.parse(json).modeFor(tv.id, listOf(tv)))
        assertEquals(0, preferences(mapOf("display_mode_${tv.key}" to "x".repeat(65))).modeFor(tv.id, listOf(tv)))
    }

    @Test fun actualOutputUsesItsOwnPreferenceAndUnsupportedModesClearToSystemChoice() {
        val preference = preferences(mapOf("display_mode_${tv.key}" to modes[0].key,
            "display_mode_${monitor.key}" to "system"))
        assertEquals(1, preference.modeFor(tv.id, listOf(monitor, tv)))
        assertEquals(0, preference.modeFor(monitor.id, listOf(tv, monitor)))
        assertEquals(0, preference.modeFor(null, listOf(tv)))
        assertEquals(0, preference.modeFor(999, listOf(tv)))
        assertEquals(0, preference.modeFor(tv.id, emptyList()))
        assertEquals(0, preferences(mapOf("display_mode_${tv.key}" to "2560x1440@144")).modeFor(tv.id, listOf(tv)))
    }

    @Test fun reconnectResolvesNewModeIdsAndNeverReusesTheOldAndroidId() {
        val preference = preferences(mapOf("display_mode_${tv.key}" to modes[1].key))
        val reconnected = tv.copy(id = 85, modes = modes.map { it.copy(id = it.id + 100) }, currentMode = 101)
        assertEquals(102, preference.modeFor(reconnected.id, listOf(reconnected)))
        assertEquals(0, preference.modeFor(tv.id, listOf(reconnected)))
        assertEquals(0, preference.modeFor(reconnected.id, listOf(reconnected.copy(modes = listOf(modes[0].copy(id = 103))))))
    }

    @Test fun displayEventsAndResumeRefreshTheWindowButPausedWindowsDoNotWriteRequests() {
        val activity = activity()
        var advertised = tv
        val mode = window(activity, outputs = { listOf(advertised) })
        mode.resume()
        assertEquals(2, activity.window.attributes.preferredDisplayModeId)
        advertised = tv.copy(modes = modes.map { it.copy(id = it.id + 10) })
        addedDisplays += ShadowDisplayManager.addDisplay("w1280dp-h720dp", "Display notification")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(12, activity.window.attributes.preferredDisplayModeId)
        mode.pause()
        advertised = tv.copy(modes = modes.map { it.copy(id = it.id + 20) })
        addedDisplays += ShadowDisplayManager.addDisplay("w1280dp-h720dp", "Paused notification")
        shadowOf(Looper.getMainLooper()).idle()
        mode.onDisplayChanged(tv.id)
        assertEquals(12, activity.window.attributes.preferredDisplayModeId)
        mode.resume()
        assertEquals(22, activity.window.attributes.preferredDisplayModeId)
    }

    @Test fun movingBetweenExistingDisplaysAndPhoneClearsThePreviousWindowPreference() {
        val activity = activity()
        var actual: Int? = tv.id
        val mode = window(activity, preferences(mapOf("display_mode_${monitor.key}" to modes[0].key)), { actual })
        mode.resume()
        assertEquals(2, activity.window.attributes.preferredDisplayModeId)
        actual = monitor.id
        mode.refresh()
        assertEquals(1, activity.window.attributes.preferredDisplayModeId)
        actual = 0
        mode.refresh()
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
        actual = tv.id
        mode.refresh()
        assertEquals(2, activity.window.attributes.preferredDisplayModeId)
        actual = null
        mode.onDisplayRemoved(tv.id)
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
    }

    @Test fun realPhoneWindowDoesNotApplyAnAvailableExternalDisplaysMode() {
        val activity = activity()
        activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = 99 }
        val mode = NativeWindowDisplayMode(activity, preferences(), outputs = { listOf(tv) }).also { windows += it }
        mode.resume()
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
    }

    @Test fun displayDisappearingDuringEnumerationClearsAStaleWindowModeAndCanRecover() {
        val activity = activity()
        var disconnected = false
        val mode = window(activity, outputs = {
            if (disconnected) throw IllegalStateException("Display was removed")
            listOf(tv)
        })
        mode.resume()
        assertEquals(2, activity.window.attributes.preferredDisplayModeId)
        disconnected = true
        mode.onDisplayRemoved(tv.id)
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
        disconnected = false
        mode.refresh()
        assertEquals(2, activity.window.attributes.preferredDisplayModeId)
    }

    @Test fun windowRequestDoesNotMasqueradeAsAnAcceptedPhysicalModeOrChangeOtherAttributes() {
        val activity = activity()
        activity.window.attributes = activity.window.attributes.apply {
            screenBrightness = .4f
            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val mode = window(activity)
        mode.resume()
        assertEquals(2, activity.window.attributes.preferredDisplayModeId)
        assertEquals(.4f, activity.window.attributes.screenBrightness, .001f)
        assertEquals(android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,
            activity.window.attributes.layoutInDisplayCutoutMode)
        assertEquals(1, tv.currentMode)
        assertEquals(DisplayModeResult.NOT_APPLIED, displayModeResult("auto", tv, tv.id))
    }
}
