package org.retros.console.emulation.settings

import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.emulation.shaders.ShaderSelection
import org.retros.console.emulation.catalog.*
import java.math.BigDecimal
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

enum class HostAspect(val value: String, val label: String) {
    CORE("core", "Core"), FOUR_THREE("4:3", "4:3"), SIXTEEN_NINE("16:9", "16:9"), STRETCH("stretch", "Stretch")
}
data class HostViewport(val width: Int, val height: Int, val integerApplied: Boolean, val integerFallback: Boolean)

/** A validated immutable runtime snapshot. Menu/exit keys are deliberately outside gameplay remapping. */
class HostSettings(
    val deadZone: Float = .35f,
    val aspect: HostAspect = HostAspect.CORE,
    val integerScaling: Boolean = false,
    val audioVolume: Float = 1f,
    val audioLatencyMs: Int = 64,
    val autosave: Boolean = true,
    inputMapping: Map<Int, Int> = defaultInputMapping,
    val metricsEnabled: Boolean=false,val metricsMask: Int=3,val metricsPosition: String="top-left",
    val shader: ShaderSelection = ShaderSelection()
) {
    val inputMapping: Map<Int, Int> = Collections.unmodifiableMap(inputMapping.toMap())
    init {
        require(metricsMask in 0..255 && metricsPosition in listOf("top-left","top-right","bottom-left","bottom-right"))
        require(deadZone.isFinite() && deadZone in .05f.. .95f) { "Dead zone must be between 5% and 95%." }
        require(audioVolume.isFinite() && audioVolume in 0f..1f) { "Audio volume must be between 0% and 100%." }
        require(audioLatencyMs in 16..250) { "Audio latency must be between 16 and 250 ms." }
        require(inputMapping.size <= allowedInputKeys.size && inputMapping.all { (key, button) -> key in allowedInputKeys && button in 0..15 }) { "Invalid gameplay input mapping." }
    }

    fun copy(deadZone: Float = this.deadZone, aspect: HostAspect = this.aspect, integerScaling: Boolean = this.integerScaling,
             audioVolume: Float = this.audioVolume, audioLatencyMs: Int = this.audioLatencyMs, autosave: Boolean = this.autosave,
             inputMapping: Map<Int, Int> = this.inputMapping,metricsEnabled: Boolean=this.metricsEnabled,metricsMask: Int=this.metricsMask,metricsPosition: String=this.metricsPosition,
             shader: ShaderSelection=this.shader) = HostSettings(deadZone, aspect, integerScaling, audioVolume, audioLatencyMs, autosave, inputMapping,metricsEnabled,metricsMask,metricsPosition,shader)

    fun remap(keyCode: Int, button: Int?): HostSettings {
        require(keyCode in allowedInputKeys && (button == null || button in 0..15)) { "This key cannot be remapped." }
        return copy(inputMapping = if (button == null) inputMapping - keyCode else inputMapping + (keyCode to button))
    }
    fun buttonMask(keys: Iterable<Int>): Int = keys.fold(0) { bits, key -> inputMapping[key]?.let { bits or (1 shl it) } ?: bits }
    fun axisMask(x: Float, y: Float): Int {
        if (!x.isFinite() || !y.isFinite()) return 0
        val directions = buildList {
            if (abs(x) > deadZone) add(if (x < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            if (abs(y) > deadZone) add(if (y < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
        }
        return buttonMask(directions)
    }

    /** Integer mode preserves whole native pixels. A small viewport falls back to the chosen fitted aspect. */
    fun viewport(width: Int, height: Int, coreWidth: Int, coreHeight: Int, coreAspect: Double): HostViewport {
        require(width in 1..65536 && height in 1..65536 && coreWidth in 1..16384 && coreHeight in 1..16384) { "Invalid video dimensions." }
        if (aspect == HostAspect.STRETCH) return HostViewport(width, height, false, false)
        if (integerScaling) {
            val scale = min(width / coreWidth, height / coreHeight)
            if (scale >= 1) return HostViewport(coreWidth * scale, coreHeight * scale, true, false)
        }
        val native = if (coreAspect.isFinite() && coreAspect in .05..20.0) coreAspect else coreWidth.toDouble() / coreHeight
        val ratio = when (aspect) { HostAspect.CORE -> native; HostAspect.FOUR_THREE -> 4.0 / 3.0; HostAspect.SIXTEEN_NINE -> 16.0 / 9.0; HostAspect.STRETCH -> error("Handled above") }
        val fittedWidth: Int
        val fittedHeight: Int
        if (width.toDouble() / height > ratio) {
            fittedHeight = height
            fittedWidth = floor(height * ratio).toInt().coerceIn(1, width)
        } else {
            fittedWidth = width
            fittedHeight = floor(width / ratio).toInt().coerceIn(1, height)
        }
        return HostViewport(fittedWidth, fittedHeight, false, integerScaling)
    }

    fun encode(): String = HostSettingsLayers.encodePatch(HostSettingsLayers.full(this))
    internal fun values(): Map<String, String> = mapOf("deadZone" to decimal(deadZone), "aspect" to aspect.value,
        "integerScaling" to integerScaling.toString(), "audioVolume" to decimal(audioVolume),
        "audioLatencyMs" to audioLatencyMs.toString(), "autosave" to autosave.toString(),"metricsEnabled" to metricsEnabled.toString(),"metricsMask" to metricsMask.toString(),"metricsPosition" to metricsPosition,"videoShader" to shader.encode())
    override fun equals(other: Any?): Boolean = other is HostSettings && deadZone == other.deadZone && aspect == other.aspect &&
        integerScaling == other.integerScaling && audioVolume == other.audioVolume && audioLatencyMs == other.audioLatencyMs && autosave == other.autosave && inputMapping == other.inputMapping && metricsEnabled==other.metricsEnabled && metricsMask==other.metricsMask && metricsPosition==other.metricsPosition && shader==other.shader
    override fun hashCode(): Int = listOf(deadZone, aspect, integerScaling, if (audioVolume == 0f) 0f else audioVolume, audioLatencyMs, autosave, inputMapping,metricsEnabled,metricsMask,metricsPosition,shader).hashCode()
    override fun toString(): String = encode()

    companion object {
        private fun decimal(value: Float) = BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
        val buttonLabels: List<String> = listOf("B", "Y", "Select", "Start", "Up", "Down", "Left", "Right", "A", "X", "L1", "R1", "L2", "R2", "L3", "R3")
        val allowedInputKeys: Set<Int> = Collections.unmodifiableSet((
            (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) + (KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) +
                (KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_SELECT) + (KeyEvent.KEYCODE_BUTTON_1..KeyEvent.KEYCODE_BUTTON_16) +
                listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
                    KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT)).toSet())
        val defaultInputMapping: Map<Int, Int> = Collections.unmodifiableMap(mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 8, KeyEvent.KEYCODE_BUTTON_B to 0, KeyEvent.KEYCODE_BUTTON_X to 9, KeyEvent.KEYCODE_BUTTON_Y to 1,
            KeyEvent.KEYCODE_BUTTON_SELECT to 2, KeyEvent.KEYCODE_BUTTON_START to 3,
            KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5, KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
            KeyEvent.KEYCODE_BUTTON_L1 to 10, KeyEvent.KEYCODE_BUTTON_R1 to 11, KeyEvent.KEYCODE_BUTTON_L2 to 12, KeyEvent.KEYCODE_BUTTON_R2 to 13,
            KeyEvent.KEYCODE_BUTTON_THUMBL to 14, KeyEvent.KEYCODE_BUTTON_THUMBR to 15,
            KeyEvent.KEYCODE_Z to 0, KeyEvent.KEYCODE_X to 8, KeyEvent.KEYCODE_ENTER to 3, KeyEvent.KEYCODE_SHIFT_RIGHT to 2))
        fun parse(json: String): HostSettings = HostSettingsLayers.resolve(mapOf(CoreSettingsLayer.SESSION to HostSettingsLayers.parsePatch(json))).settings
    }
}

/** Null input targets mean an explicit unmap; an absent key inherits from a lower layer. */
class HostSettingsPatch(values: Map<String, String> = emptyMap(), inputMapping: Map<Int, Int?> = emptyMap()) {
    val values: Map<String, String> = Collections.unmodifiableMap(values.toMap())
    val inputMapping: Map<Int, Int?> = Collections.unmodifiableMap(inputMapping.toMap())
    init {
        values.forEach { (key, value) -> HostSettingsLayers.schema.validate(key, value) }
        require(inputMapping.size <= HostSettings.allowedInputKeys.size && inputMapping.all { (key, button) -> key in HostSettings.allowedInputKeys && (button == null || button in 0..15) }) { "Invalid input override." }
    }
    override fun equals(other: Any?) = other is HostSettingsPatch && values == other.values && inputMapping == other.inputMapping
    override fun hashCode() = 31 * values.hashCode() + inputMapping.hashCode()
}

data class HostSettingsResolution(val settings: HostSettings, val origins: Map<String, CoreSettingsLayer>, val inputOrigins: Map<Int, CoreSettingsLayer>)

object HostSettingsLayers {
    val schema: CoreOptionSchema = CoreOptionSchema.parse(JSONObject("""{"schemaVersion":1,"options":[
        {"key":"deadZone","label":"Dead zone","type":"decimal","default":"0.35","minimum":0.05,"maximum":0.95},
        {"key":"aspect","label":"Aspect ratio","type":"choice","default":"core","choices":["core","4:3","16:9","stretch"]},
        {"key":"integerScaling","label":"Integer scaling","type":"boolean","default":"false"},
        {"key":"audioVolume","label":"Audio volume","type":"decimal","default":"1.0","minimum":0.0,"maximum":1.0},
        {"key":"audioLatencyMs","label":"Audio latency","type":"integer","default":"64","minimum":16,"maximum":250},
        {"key":"autosave","label":"Autosave","type":"boolean","default":"true"},
        {"key":"metricsEnabled","label":"Metrics overlay","type":"boolean","default":"false"},
        {"key":"videoShader","label":"Video shader","type":"text","default":"off","maxLength":4096},
        {"key":"metricsMask","label":"Selected metrics","type":"integer","default":"3","minimum":0,"maximum":255},
        {"key":"metricsPosition","label":"Overlay position","type":"choice","default":"top-left","choices":["top-left","top-right","bottom-left","bottom-right"]}
    ]}"""))

    fun resolve(layers: Map<CoreSettingsLayer, HostSettingsPatch>): HostSettingsResolution {
        val resolved = CoreSettingsSnapshots.from(schema, layers.mapValues { it.value.values }).resolve(schema)
        val input = HostSettings.defaultInputMapping.toMutableMap()
        val origins = HostSettings.allowedInputKeys.associateWith { CoreSettingsLayer.RECOMMENDED }.toMutableMap()
        for (layer in CoreSettingsLayer.entries) layers[layer]?.inputMapping?.forEach { (key, button) ->
            if (button == null) input.remove(key) else input[key] = button
            origins[key] = layer
        }
        fun value(key: String) = resolved.getValue(key).value
        return HostSettingsResolution(HostSettings(value("deadZone").toFloat(), HostAspect.entries.single { it.value == value("aspect") },
            value("integerScaling").toBooleanStrict(), value("audioVolume").toFloat(), value("audioLatencyMs").toInt(), value("autosave").toBooleanStrict(), input,value("metricsEnabled").toBooleanStrict(),value("metricsMask").toInt(),value("metricsPosition"), ShaderSelection.parse(value("videoShader"))),
            resolved.mapValues { it.value.layer }, origins.toMap())
    }

    fun full(settings: HostSettings) = HostSettingsPatch(settings.values(), HostSettings.allowedInputKeys.associateWith { settings.inputMapping[it] })
    fun diff(before: HostSettings, after: HostSettings) = HostSettingsPatch(
        after.values().filter { (key, value) -> before.values()[key] != value },
        HostSettings.allowedInputKeys.filter { before.inputMapping[it] != after.inputMapping[it] }.associateWith { after.inputMapping[it] })
    fun merge(existing: HostSettingsPatch, delta: HostSettingsPatch) = HostSettingsPatch(existing.values + delta.values, existing.inputMapping + delta.inputMapping)
    fun resetField(patch: HostSettingsPatch, field: String): HostSettingsPatch {
        require(field in schema.byKey)
        return HostSettingsPatch(patch.values - field, patch.inputMapping)
    }
    fun resetInput(patch: HostSettingsPatch, keyCode: Int): HostSettingsPatch {
        require(keyCode in HostSettings.allowedInputKeys)
        return HostSettingsPatch(patch.values, patch.inputMapping - keyCode)
    }
    fun encodePatch(patch: HostSettingsPatch): String = JSONObject().put("schemaVersion", 1)
        .put("values", JSONObject(patch.values.toSortedMap()))
        .put("inputMapping", JSONArray(patch.inputMapping.toSortedMap().map { (key, button) -> JSONObject().put("keyCode", key).put("button", button ?: JSONObject.NULL) }))
        .toString()

    fun parsePatch(json: String): HostSettingsPatch {
        try {
            val root = boundedJsonObject(json, 32768)
            root.only("schemaVersion", "values", "inputMapping")
            require(root.integer("schemaVersion", 1, Int.MAX_VALUE) == 1) { "Unsupported host settings schema." }
            val values = root.objectValue("values")
            require(values.length() <= schema.options.size)
            val fields = values.keys().asSequence().associateWith { key ->
                val value = values.get(key)
                require(value is String) { "Host option values must be strings." }
                schema.validate(key, value)
                if (key == "videoShader") ShaderSelection.parse(value)
                value
            }
            val inputs = root.array("inputMapping", 0, HostSettings.allowedInputKeys.size).objects().map { row ->
                row.only("keyCode", "button")
                val key = row.integer("keyCode", 0, 1000)
                require(key in HostSettings.allowedInputKeys) { "Reserved keys cannot be remapped." }
                require(row.has("button"))
                key to if (row.isNull("button")) null else row.integer("button", 0, 15)
            }
            require(inputs.map { it.first }.distinct().size == inputs.size) { "Duplicate input mapping." }
            return HostSettingsPatch(fields, inputs.toMap())
        } catch (failure: org.json.JSONException) { throw IllegalArgumentException("Invalid host settings JSON.", failure) }
    }

    fun storageKey(coreId: String, layer: CoreSettingsLayer, scopeId: String): String {
        require(coreId.matches(Regex("[a-z0-9][a-z0-9._-]{0,63}")))
        require(scopeId.isNotBlank() && scopeId.length <= 512)
        val token = MessageDigest.getInstance("SHA-256").digest(scopeId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
        return "native.host.v1.$coreId.${layer.name.lowercase(Locale.ROOT)}.$token"
    }
}
