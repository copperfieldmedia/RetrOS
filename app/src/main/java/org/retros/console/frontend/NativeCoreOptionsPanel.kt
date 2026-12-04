package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.retros.console.emulation.catalog.CoreOptionSchema
import org.retros.console.emulation.catalog.CoreOptionType
import org.retros.console.theme.ConsoleButton
import org.retros.console.theme.LocalTokens
import org.retros.console.theme.Panel
import org.retros.console.theme.consoleTextNavigation
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.roundToLong

/** The owner applies live values and persists restart-sensitive values for the next launch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun NativeCoreOptionsPanel(schema: CoreOptionSchema, values: Map<String, String>, onChange: (String, String) -> Unit) {
    var choiceKey by remember(schema) { mutableStateOf<String?>(null) }
    val groups=remember(schema){schema.options.map {it.category}.distinct()}
    var category by remember(schema){mutableStateOf(groups.firstOrNull().orEmpty())}
    var query by remember(schema){mutableStateOf("")}
    val visible=remember(schema,category,query) {
        val words=query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
        schema.options.filter { option ->
            if(words.isEmpty())category.isEmpty() || option.category==category
            else words.all { word -> listOf(option.label,option.key,option.category,option.description).any {it.contains(word,true)} }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (schema.options.isEmpty()) Text("This core has no exposed options.", color = LocalTokens.current.muted)
        if(schema.options.size>8)org.retros.console.theme.ConsoleTextField(query,{query=it.take(160)},label={Text("Find core setting")},singleLine=true,modifier=Modifier.fillMaxWidth())
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            groups.forEach {name->ConsoleButton(name,{category=name;query=""},primary=category==name && query.isBlank())}
            if(groups.size>1)ConsoleButton("All",{category="";query=""},primary=category.isEmpty() && query.isBlank())
        }
        if(schema.options.isNotEmpty())Text("${visible.size} of ${schema.options.size} options",color=LocalTokens.current.muted)
        if(visible.isEmpty() && query.isNotBlank())Text("No matching settings",color=LocalTokens.current.muted)
        visible.forEach { option ->
            key(option.key) {
                val value = values[option.key] ?: option.defaultValue
                Panel(Modifier.fillMaxWidth()) {
                    val controlHasLabel = option.unavailableReason.isBlank() && option.accepts(value) &&
                        option.type in setOf(CoreOptionType.BOOLEAN, CoreOptionType.INTEGER, CoreOptionType.DECIMAL)
                    if (!controlHasLabel) Text(option.label)
                    if(option.description.isNotBlank())Text(option.description,color=LocalTokens.current.muted)
                    if(option.restartRequired)Text("Requires game restart",color=LocalTokens.current.secondaryText)
                    when {
                        option.unavailableReason.isNotBlank() -> Text(option.unavailableReason,color=LocalTokens.current.muted)
                        !option.accepts(value) -> Text("The saved value is invalid. Correct this option in Emulation → Core options before launching.", color = LocalTokens.current.error)
                        option.type == CoreOptionType.CHOICE -> ConsoleButton(option.displayValue(value), { choiceKey = option.key })
                        option.type == CoreOptionType.BOOLEAN -> SettingToggle(option.label, if(option.restartRequired)"Applies next launch." else "Applies while running.", value.toBooleanStrict()) { onChange(option.key, it.toString()) }
                        option.type == CoreOptionType.INTEGER || option.type == CoreOptionType.DECIMAL -> {
                            val minimum = option.minimum!!
                            val maximum = option.maximum!!
                            val range = minimum.toFloat()..maximum.toFloat()
                            val increment = if (option.type == CoreOptionType.INTEGER) 1f else (range.endInclusive - range.start) / 100f
                            fun encode(number: Float): String = if (option.type == CoreOptionType.INTEGER) number.toDouble().coerceIn(minimum, maximum).roundToLong().toString()
                                else BigDecimal.valueOf(number.toDouble().coerceIn(minimum, maximum)).round(MathContext(7, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
                            // Extreme/narrow numeric schemas retain an exact text editor when Float sliders lose precision.
                            val sliderSafe = remember(option) {range.start.isFinite() && range.endInclusive.isFinite() && range.start < range.endInclusive && increment.isFinite() && increment > 0 &&
                                range.start + increment > range.start && range.endInclusive - increment < range.endInclusive &&
                                (if (option.type == CoreOptionType.INTEGER) minimum >= -16_777_216 && maximum <= 16_777_216 else {
                                    val samples = (0..100).map { step -> encode((range.start.toDouble() + (range.endInclusive.toDouble() - range.start) * step / 100).toFloat()) }
                                    samples.all(option::accepts) && samples.distinct().size == samples.size
                                })}
                            if (sliderSafe) SettingSlider(option.label, value.toFloat().coerceIn(range), range, { number ->
                                val encoded = encode(number)
                                if (option.accepts(encoded)) onChange(option.key, encoded)
                            }, value, increment)
                            else {
                                var draft by remember(option.key, value) { mutableStateOf(value) }
                                org.retros.console.theme.ConsoleTextField(draft, { draft = it.take(option.maxLength) }, label = { Text("${option.label} value") }, singleLine = true, modifier = Modifier.consoleTextNavigation().fillMaxWidth())
                                ConsoleButton("Apply ${option.label}", { onChange(option.key, draft) }, enabled = draft != value && option.accepts(draft))
                            }
                        }
                        else -> {
                            var draft by remember(option.key, value) { mutableStateOf(value) }
                            org.retros.console.theme.ConsoleTextField(draft, { draft = it.take(option.maxLength) }, label = { Text("${option.label} value") }, singleLine = true, modifier = Modifier.consoleTextNavigation().fillMaxWidth())
                            ConsoleButton("Apply ${option.label}", { onChange(option.key, draft) }, enabled = draft != value && option.accepts(draft))
                        }
                    }
                }
            }
        }
        if (schema.options.any { it.restartRequired }) Text("Restart changes are saved for the next game launch.", color = LocalTokens.current.muted)
    }
    choiceKey?.let(schema.byKey::get)?.takeIf { it.type == CoreOptionType.CHOICE }?.let { option ->
        SelectionDialog(option.label, option.choices.map { it to option.displayValue(it) }, values[option.key] ?: option.defaultValue,
            { value -> if (option.accepts(value)) onChange(option.key, value); choiceKey = null }, { choiceKey = null })
    }
}
