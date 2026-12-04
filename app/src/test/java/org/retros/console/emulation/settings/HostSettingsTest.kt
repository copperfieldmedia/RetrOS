package org.retros.console.emulation.settings

import android.app.Application
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HostSettingsTest {
    private val a = KeyEvent.KEYCODE_BUTTON_A
    private val b = KeyEvent.KEYCODE_BUTTON_B
    private fun document() = JSONObject(HostSettingsLayers.encodePatch(HostSettingsPatch()))

    @Test fun defaultMappingsMatchLibretroAndNeverConsumeMenuOrEscapeKeys() {
        val settings = HostSettings()
        assertEquals(.35f, settings.deadZone)
        assertEquals(64, settings.audioLatencyMs)
        assertTrue(settings.autosave)
        assertEquals((1 shl 8) or 1 or (1 shl 3), settings.buttonMask(listOf(a, b, KeyEvent.KEYCODE_BUTTON_START)))
        assertEquals(0, settings.buttonMask(listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_HOME)))
        assertEquals(16, HostSettings.buttonLabels.size)
        for (key in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_F1, KeyEvent.KEYCODE_VOLUME_UP)) {
            assertThrows(IllegalArgumentException::class.java) { settings.remap(key, 0) }
        }
    }

    @Test fun snapshotsAndPatchesDefensivelyCopyMutableInput() {
        val mapping = mutableMapOf(a to 8)
        val settings = HostSettings(inputMapping = mapping)
        mapping[a] = 0
        assertEquals(8, settings.inputMapping[a])
        assertThrows(UnsupportedOperationException::class.java) { (settings.inputMapping as MutableMap<Int, Int>)[a] = 0 }
        val values = mutableMapOf("autosave" to "false")
        val input = mutableMapOf<Int, Int?>(a to null)
        val patch = HostSettingsPatch(values, input)
        values["autosave"] = "true"
        input[a] = 0
        assertEquals("false", patch.values["autosave"])
        assertTrue(patch.inputMapping.containsKey(a))
        assertNull(patch.inputMapping[a])
    }

    @Test fun fullRoundtripPreservesExplicitUnmappingAndAllValidatedFields() {
        val settings = HostSettings(.05f, HostAspect.SIXTEEN_NINE, true, Float.MIN_VALUE, 250, false)
            .remap(a, null).remap(KeyEvent.KEYCODE_Q, 15)
        assertEquals(settings, HostSettings.parse(settings.encode()))
        assertEquals(settings.hashCode(), HostSettings.parse(settings.encode()).hashCode())
        val empty = HostSettings(inputMapping = emptyMap())
        assertTrue(HostSettings.parse(empty.encode()).inputMapping.isEmpty())
        assertEquals(HostSettings(audioVolume = 0f).hashCode(), HostSettings(audioVolume = -0f).hashCode())
        val patch = HostSettingsPatch(mapOf("aspect" to "4:3"), mapOf(a to null, b to 8))
        assertEquals(patch, HostSettingsLayers.parsePatch(HostSettingsLayers.encodePatch(patch)))
    }

    @Test fun malformedPersistedSettingsFailBeforeReachingRuntime() {
        val malformed = listOf("", "[]", "{", document().toString() + " trailing",
            document().put("schemaVersion", 2).toString(), document().put("unknown", true).toString(),
            document().put("values", JSONObject().put("autosave", true)).toString(),
            document().put("values", JSONObject().put("unknown", "true")).toString(),
            document().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", KeyEvent.KEYCODE_HOME).put("button", 0))).toString(),
            document().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", a).put("button", 16))).toString(),
            document().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", a).put("button", "8"))).toString(),
            document().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", a))).toString(),
            document().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", a).put("button", 0)).put(JSONObject().put("keyCode", a).put("button", 1))).toString(),
            document().put("values", JSONObject().put("aspect", "core".repeat(9000))).toString())
        for (bad in malformed) assertThrows(bad.take(80), IllegalArgumentException::class.java) { HostSettingsLayers.parsePatch(bad) }
        for ((field, value) in listOf("deadZone" to "NaN", "deadZone" to "0.01", "deadZone" to "0.96", "aspect" to "cinema",
            "audioVolume" to "1.01", "audioVolume" to "-0.1", "audioVolume" to "1e0", "audioLatencyMs" to "15",
            "audioLatencyMs" to "251", "audioLatencyMs" to "17.5", "audioLatencyMs" to "9223372036854775808", "autosave" to "TRUE")) {
            assertThrows("$field=$value", IllegalArgumentException::class.java) { HostSettingsPatch(mapOf(field to value)) }
        }
        assertThrows(IllegalArgumentException::class.java) { HostSettings(deadZone = Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { HostSettings(audioVolume = Float.POSITIVE_INFINITY) }
    }

    @Test fun layersResolveByFieldAndInputWithProvenanceRegardlessOfMapOrder() {
        val layers = linkedMapOf(
            CoreSettingsLayer.SESSION to HostSettingsPatch(mapOf("audioVolume" to "0.2"), mapOf(a to null)),
            CoreSettingsLayer.GAME to HostSettingsPatch(mapOf("audioVolume" to "0.4", "aspect" to "4:3"), mapOf(a to 1)),
            CoreSettingsLayer.CORE to HostSettingsPatch(mapOf("audioVolume" to "0.6", "autosave" to "false"), mapOf(b to 9)),
            CoreSettingsLayer.CONSOLE to HostSettingsPatch(mapOf("deadZone" to "0.25")),
            CoreSettingsLayer.DEVICE to HostSettingsPatch(mapOf("audioLatencyMs" to "96")),
            CoreSettingsLayer.RECOMMENDED to HostSettingsPatch(mapOf("audioVolume" to "0.8")))
        val result = HostSettingsLayers.resolve(layers)
        assertEquals(.2f, result.settings.audioVolume)
        assertEquals(HostAspect.FOUR_THREE, result.settings.aspect)
        assertFalse(result.settings.autosave)
        assertEquals(.25f, result.settings.deadZone)
        assertEquals(96, result.settings.audioLatencyMs)
        assertFalse(result.settings.inputMapping.containsKey(a))
        assertEquals(9, result.settings.inputMapping[b])
        assertEquals(CoreSettingsLayer.SESSION, result.origins["audioVolume"])
        assertEquals(CoreSettingsLayer.GAME, result.origins["aspect"])
        assertEquals(CoreSettingsLayer.DEVICE, result.origins["audioLatencyMs"])
        assertEquals(CoreSettingsLayer.RECOMMENDED, result.origins["integerScaling"])
        assertEquals(CoreSettingsLayer.SESSION, result.inputOrigins[a])
        assertEquals(CoreSettingsLayer.CORE, result.inputOrigins[b])
        val resetSession = HostSettingsLayers.resolve(layers - CoreSettingsLayer.SESSION)
        assertEquals(.4f, resetSession.settings.audioVolume)
        assertEquals(1, resetSession.settings.inputMapping[a])
    }

    @Test fun fieldAndInputResetExposeInheritanceWithoutLosingOtherOverrides() {
        val original = HostSettingsPatch(mapOf("aspect" to "4:3", "audioVolume" to "0.5"), mapOf(a to null, b to 9))
        val reset = HostSettingsLayers.resetInput(HostSettingsLayers.resetField(original, "aspect"), a)
        val result = HostSettingsLayers.resolve(mapOf(CoreSettingsLayer.CORE to HostSettingsPatch(mapOf("aspect" to "16:9"), mapOf(a to 1)), CoreSettingsLayer.GAME to reset))
        assertEquals(HostAspect.SIXTEEN_NINE, result.settings.aspect)
        assertEquals(.5f, result.settings.audioVolume)
        assertEquals(1, result.settings.inputMapping[a])
        assertEquals(9, result.settings.inputMapping[b])
        assertTrue(original.inputMapping.containsKey(a))
        assertEquals("4:3", original.values["aspect"])
    }

    @Test fun diffAndAtomicMergeDoNotPinUnchangedInheritedPreferences() {
        val before = HostSettings(audioVolume = .5f, audioLatencyMs = 96)
        val after = before.copy(aspect = HostAspect.STRETCH).remap(a, null)
        val delta = HostSettingsLayers.diff(before, after)
        assertEquals(mapOf("aspect" to "stretch"), delta.values)
        assertEquals(mapOf<Int, Int?>(a to null), delta.inputMapping)
        val alreadySaved = HostSettingsPatch(mapOf("autosave" to "false"), mapOf(b to 9))
        val merged = HostSettingsLayers.merge(alreadySaved, delta)
        assertEquals(mapOf("autosave" to "false", "aspect" to "stretch"), merged.values)
        assertEquals(mapOf<Int, Int?>(a to null, b to 9), merged.inputMapping)
        assertFalse(merged.values.containsKey("audioLatencyMs"))
    }

    @Test fun deadZoneAndAxisInputRespectRemappingAndRejectNonFiniteMotion() {
        val settings = HostSettings().remap(KeyEvent.KEYCODE_DPAD_LEFT, 8).remap(KeyEvent.KEYCODE_DPAD_DOWN, null)
        assertEquals(0, settings.axisMask(.35f, -.35f))
        assertEquals(1 shl 8, settings.axisMask(-.36f, .6f))
        assertEquals((1 shl 7) or (1 shl 4), settings.axisMask(1f, -1f))
        assertEquals(0, settings.axisMask(Float.NaN, 1f))
        assertEquals(0, settings.axisMask(1f, Float.POSITIVE_INFINITY))
    }

    @Test fun viewportUsesWholePixelsThenSafeAspectFitWhenScreenIsTooSmall() {
        val integer = HostSettings(integerScaling = true)
        assertEquals(HostViewport(1120, 1008, true, false), integer.viewport(1920, 1080, 160, 144, 10.0 / 9.0))
        assertEquals(HostViewport(88, 80, false, true), integer.viewport(100, 80, 160, 144, 10.0 / 9.0))
        assertEquals(HostViewport(100, 75, false, true), integer.copy(aspect = HostAspect.FOUR_THREE).viewport(100, 80, 160, 144, 10.0 / 9.0))
        assertEquals(HostViewport(1920, 1080, false, false), integer.copy(aspect = HostAspect.STRETCH).viewport(1920, 1080, 160, 144, 10.0 / 9.0))
        assertEquals(HostViewport(1200, 900, false, false), HostSettings(aspect = HostAspect.FOUR_THREE).viewport(1600, 900, 160, 144, 10.0 / 9.0))
        assertEquals(HostViewport(100, 90, false, false), HostSettings().viewport(100, 100, 160, 144, Double.NaN))
        assertThrows(IllegalArgumentException::class.java) { integer.viewport(0, 1080, 160, 144, 1.0) }
    }

    @Test fun storageKeysAreScopedOpaqueAndIndependentOfLocale() {
        val expected = HostSettingsLayers.storageKey("sameboy", CoreSettingsLayer.DEVICE, "phone-A")
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(expected, HostSettingsLayers.storageKey("sameboy", CoreSettingsLayer.DEVICE, "phone-A"))
        } finally { Locale.setDefault(old) }
        assertNotEquals(expected, HostSettingsLayers.storageKey("sameboy", CoreSettingsLayer.GAME, "phone-A"))
        assertNotEquals(expected, HostSettingsLayers.storageKey("sameboy", CoreSettingsLayer.DEVICE, "phone-B"))
        assertFalse(expected.contains("phone-A"))
        assertThrows(IllegalArgumentException::class.java) { HostSettingsLayers.storageKey("../sameboy", CoreSettingsLayer.GAME, "game") }
    }
}
