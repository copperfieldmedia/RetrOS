package org.retros.console.emulation.catalog

import org.json.JSONObject

enum class CoreOptionType { BOOLEAN, INTEGER, DECIMAL, CHOICE, TEXT }

data class CoreOptionDefinition(
    val key: String, val label: String, val type: CoreOptionType, val defaultValue: String,
    val choices: Set<String> = emptySet(), val minimum: Double? = null, val maximum: Double? = null,
    val maxLength: Int = 256, val restartRequired: Boolean = false,
    val group: String="", val description: String="", val unavailableReason: String="",
    val choiceLabels: Map<String,String> = emptyMap()
) {
    fun displayValue(value: String)=choiceLabels[value] ?: value
    val category: String get() {
        if(group.isNotBlank())return group
        val text="$key $label".lowercase()
        return when {
            listOf("input","controller","joypad","gamepad","button","rumble","deadzone","port ").any {it in text}->"Controls"
            listOf("audio","sound","volume","sample","dsp").any {it in text}->"Audio"
            listOf("video","display","render","palette","color","colour","filter","resolution","shader","texture","aspect","overscan","pixel","framebuffer","pgxp").any {it in text}->"Picture"
            listOf("bios","region","model","system","console","clock","rtc","cpu").any {it in text}->"System"
            else->"Advanced"
        }
    }
    fun accepts(value: String): Boolean {
        if (value.length > maxLength || value.any { it.code < 32 || it.code == 127 }) return false
        return when (type) {
            CoreOptionType.BOOLEAN -> value == "true" || value == "false"
            CoreOptionType.INTEGER -> value.matches(Regex("-?(0|[1-9][0-9]*)")) && value.toLongOrNull()?.let { number -> inBounds(number.toDouble()) } == true
            CoreOptionType.DECIMAL -> value.matches(Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?")) && value.toDoubleOrNull()?.let { it.isFinite() && inBounds(it) } == true
            CoreOptionType.CHOICE -> value in choices
            CoreOptionType.TEXT -> true
        }
    }
    private fun inBounds(value: Double) = (minimum == null || value >= minimum) && (maximum == null || value <= maximum)
}

class CoreOptionSchema private constructor(val schemaVersion: Int, val options: List<CoreOptionDefinition>) {
    val byKey: Map<String, CoreOptionDefinition> = options.associateBy { it.key }
    fun validate(key: String, value: String) {
        require(byKey[key]?.accepts(value) == true) { "Unknown or invalid core option: $key" }
    }
    companion object {
        fun parse(json: JSONObject): CoreOptionSchema {
            json.only("schemaVersion", "options")
            require(json.integer("schemaVersion", 1, Int.MAX_VALUE) == 1) { "Unsupported core option schema" }
            val options = json.array("options", 0, 256).objects().map { option ->
                option.only("key", "label", "type", "default", "choices", "choiceLabels", "minimum", "maximum", "maxLength", "restartRequired", "group", "description", "unavailableReason")
                val type = when (option.text("type", 16)) {
                    "boolean" -> CoreOptionType.BOOLEAN
                    "integer" -> CoreOptionType.INTEGER
                    "decimal" -> CoreOptionType.DECIMAL
                    "choice" -> CoreOptionType.CHOICE
                    "text" -> CoreOptionType.TEXT
                    else -> throw IllegalArgumentException("Unsupported core option type")
                }
                val key = option.text("key", 128).matching(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}"), "core option key")
                fun bound(name: String): Double? {
                    if (!option.has(name)) return null
                    val value = option.get(name)
                    require(value is Number && value.toDouble().isFinite() && value.toDouble() in -1_000_000_000.0..4_294_967_295.0) { "Invalid option bound" }
                    return value.toDouble()
                }
                val minimum = bound("minimum")
                val maximum = bound("maximum")
                val numeric = type == CoreOptionType.INTEGER || type == CoreOptionType.DECIMAL
                require(if (numeric) minimum != null && maximum != null && minimum <= maximum else minimum == null && maximum == null) { "Numeric options need ordered finite bounds" }
                if (type == CoreOptionType.INTEGER) require(minimum == minimum!!.toLong().toDouble() && maximum == maximum!!.toLong().toDouble()) { "Integer bounds must be whole numbers" }
                val choices = if (option.has("choices")) option.strings("choices", 1, 128, 256) else emptySet()
                require((type == CoreOptionType.CHOICE) == choices.isNotEmpty()) { "Only choice options declare choices" }
                val labels=if(option.has("choiceLabels"))option.getJSONObject("choiceLabels").let {json->
                    require(type==CoreOptionType.CHOICE && json.length()<=choices.size)
                    json.keys().asSequence().associateWith {value->require(value in choices);json.text(value,160)}
                } else emptyMap()
                val maxLength = if (option.has("maxLength")) option.integer("maxLength", 1, 4096) else 256
                val default = option.get("default")
                require(default is String) { "Option default must be a string" }
                CoreOptionDefinition(key, option.text("label", 160), type, default, choices, minimum, maximum, maxLength,
                    if (option.has("restartRequired")) option.boolean("restartRequired") else false,
                    option.optString("group").also {require(it.length<=48 && (it.isEmpty() || it.matches(Regex("[A-Za-z0-9][A-Za-z0-9 &()/-]*"))))},
                    option.optString("description").also {require(it.length<=4096 && '\u0000' !in it)},
                    option.optString("unavailableReason").also {require(it.length<=512 && '\u0000' !in it)},labels).also {
                    require(it.accepts(default)) { "Invalid default for $key" }
                    require(choices.all { choice -> it.accepts(choice) }) { "Choice exceeds option limits" }
                }
            }
            require(options.map { it.key }.distinct().size == options.size) { "Duplicate core option key" }
            return CoreOptionSchema(1, options)
        }
    }
}

enum class CoreSettingsLayer { RECOMMENDED, DEVICE, CONSOLE, CORE, GAME, SESSION }
data class ResolvedCoreSetting(val value: String, val layer: CoreSettingsLayer, val schemaDefault: Boolean = false)

/** Immutable map snapshots; persistence remains owned by the caller's existing settings store. */
class CoreSettingsSnapshots private constructor(private val layers: Map<CoreSettingsLayer, Map<String, String>>) {
    fun layer(layer: CoreSettingsLayer): Map<String, String> = layers[layer].orEmpty().toMap()
    fun withValue(schema: CoreOptionSchema, layer: CoreSettingsLayer, key: String, value: String): CoreSettingsSnapshots {
        schema.validate(key, value)
        return CoreSettingsSnapshots(layers + (layer to (layers[layer].orEmpty() + (key to value))))
    }
    fun reset(layer: CoreSettingsLayer, key: String): CoreSettingsSnapshots = CoreSettingsSnapshots(layers + (layer to (layers[layer].orEmpty() - key)))
    fun resetLayer(layer: CoreSettingsLayer): CoreSettingsSnapshots = CoreSettingsSnapshots(layers - layer)
    fun resolve(schema: CoreOptionSchema): Map<String, ResolvedCoreSetting> {
        val result = schema.options.associate { it.key to ResolvedCoreSetting(it.defaultValue, CoreSettingsLayer.RECOMMENDED, true) }.toMutableMap()
        for (layer in CoreSettingsLayer.entries) for ((key, value) in layers[layer].orEmpty()) {
            schema.validate(key, value)
            result[key] = ResolvedCoreSetting(value, layer)
        }
        return result.toMap()
    }
    companion object {
        fun empty() = CoreSettingsSnapshots(emptyMap())
        fun from(schema: CoreOptionSchema, layers: Map<CoreSettingsLayer, Map<String, String>>): CoreSettingsSnapshots {
            require(layers.values.sumOf { it.size } <= 1536) { "Too many setting overrides" }
            layers.values.forEach { values -> values.forEach { (key, value) -> schema.validate(key, value) } }
            return CoreSettingsSnapshots(layers.mapValues { it.value.toMap() })
        }
    }
}
