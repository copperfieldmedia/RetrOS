package org.retros.console.emulation.catalog

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CoreSettingsTest {
    private fun definition(key: String, type: String, default: String) = JSONObject().put("key", key).put("label", key).put("type", type).put("default", default)
    private fun schema(vararg definitions: JSONObject) = CoreOptionSchema.parse(JSONObject().put("schemaVersion", 1).put("options", JSONArray(definitions.toList())))
    private fun quality() = definition("quality", "choice", "normal").put("choices", JSONArray(listOf("low", "normal", "high")))
    private fun options() = schema(quality(), definition("enabled", "boolean", "true"),
        definition("frames", "integer", "2").put("minimum", 0).put("maximum", 10),
        definition("mix", "decimal", "0.5").put("minimum", 0.0).put("maximum", 1.0),
        definition("label", "text", "").put("maxLength", 12))

    @Test fun choiceLabelsDoNotChangeStoredValuesOrAllowUndeclaredChoices() {
        val q=quality().put("choiceLabels",JSONObject().put("normal","Normal quality"))
        val option=schema(q).byKey.getValue("quality")
        assertEquals("Normal quality",option.displayValue("normal"))
        assertEquals("high",option.displayValue("high"));assertFalse(option.accepts("Normal quality"))
        q.getJSONObject("choiceLabels").put("unknown","Not a choice")
        assertThrows(IllegalArgumentException::class.java){schema(q)}
    }

    @Test fun layeredValuesHaveDeterministicPrecedenceAndPerOptionProvenance() {
        val schema = options()
        val layers = CoreSettingsLayer.entries.reversed().associateWith { layer ->
            mapOf("frames" to layer.ordinal.toString())
        }.toMutableMap()
        layers[CoreSettingsLayer.CONSOLE] = layers.getValue(CoreSettingsLayer.CONSOLE) + ("quality" to "high")
        val resolved = CoreSettingsSnapshots.from(schema, layers).resolve(schema)
        assertEquals(ResolvedCoreSetting("5", CoreSettingsLayer.SESSION), resolved["frames"])
        assertEquals(ResolvedCoreSetting("high", CoreSettingsLayer.CONSOLE), resolved["quality"])
        assertEquals(ResolvedCoreSetting("true", CoreSettingsLayer.RECOMMENDED, true), resolved["enabled"])
    }

    @Test fun resetExposesTheNextLayerWithoutChangingOtherSnapshotsOrOptions() {
        val schema = options()
        var current = CoreSettingsSnapshots.empty()
        for (layer in CoreSettingsLayer.entries) current = current.withValue(schema, layer, "frames", layer.ordinal.toString())
        val original = current
        for (layer in CoreSettingsLayer.entries.reversed()) {
            assertEquals(layer, current.resolve(schema).getValue("frames").layer)
            current = current.reset(layer, "frames")
        }
        assertEquals(ResolvedCoreSetting("2", CoreSettingsLayer.RECOMMENDED, true), current.resolve(schema)["frames"])
        assertEquals("5", original.resolve(schema).getValue("frames").value)
        val withGame = original.withValue(schema, CoreSettingsLayer.GAME, "quality", "high")
        assertEquals("normal", withGame.resetLayer(CoreSettingsLayer.GAME).resolve(schema).getValue("quality").value)
        assertEquals("5", withGame.resetLayer(CoreSettingsLayer.GAME).resolve(schema).getValue("frames").value)
    }

    @Test fun validatedWritesRejectUnknownValuesAndLeaveOriginalSnapshotIntact() {
        val schema = options()
        val original = CoreSettingsSnapshots.empty().withValue(schema, CoreSettingsLayer.GAME, "quality", "high")
        val bad = listOf("unknown" to "true", "enabled" to "1", "enabled" to "TRUE", "frames" to "11", "frames" to "1.5",
            "frames" to "01", "frames" to "9223372036854775808", "mix" to "NaN", "mix" to "Infinity", "mix" to "1e0",
            "mix" to "-0.1", "quality" to "ultra", "label" to "too long for the configured option", "label" to "new\nline")
        for ((key, value) in bad) assertThrows("$key=$value", IllegalArgumentException::class.java) {
            original.withValue(schema, CoreSettingsLayer.SESSION, key, value)
        }
        assertEquals(ResolvedCoreSetting("high", CoreSettingsLayer.GAME), original.resolve(schema)["quality"])
        assertTrue(original.layer(CoreSettingsLayer.SESSION).isEmpty())
    }

    @Test fun snapshotImportRejectsInvalidPersistedOverridesRatherThanHidingThem() {
        val schema = options()
        assertThrows(IllegalArgumentException::class.java) {
            CoreSettingsSnapshots.from(schema, mapOf(CoreSettingsLayer.GAME to mapOf("quality" to "bad")))
        }
        val mutable = mutableMapOf("quality" to "high")
        val snapshots = CoreSettingsSnapshots.from(schema, mapOf(CoreSettingsLayer.GAME to mutable))
        mutable["quality"] = "low"
        assertEquals("high", snapshots.resolve(schema).getValue("quality").value)
    }

    @Test fun malformedOptionSchemasCannotReachASettingsEditor() {
        for (bad in listOf(
            quality().put("default", "unknown"),
            quality().put("choices", JSONArray(listOf("normal", "normal"))),
            quality().put("minimum", 0),
            quality().put("restartRequired", "true"),
            definition("frames", "integer", "1").put("minimum", 10).put("maximum", 0),
            definition("frames", "integer", "1").put("minimum", 0.5).put("maximum", 10),
            definition("frames", "integer", "1"),
            definition("text", "text", "abc").put("maxLength", 2),
            definition("../unsafe", "boolean", "true"),
            definition("boolean", "boolean", "true").put("choices", JSONArray(listOf("true", "false")))
        )) assertThrows(IllegalArgumentException::class.java) { schema(bad) }
        assertThrows(IllegalArgumentException::class.java) { schema(quality(), quality()) }
    }
}
