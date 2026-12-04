package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import org.retros.console.theme.*

@Composable fun GamingBackgroundControls(spec: ThemeSpec,change: (ThemeSpec)->Unit) {
    ChoiceRow("Symbols",listOf("Mixed","Consoles","Games"),spec.symbolSet.replaceFirstChar {it.uppercase()}) {change(spec.copy(symbolSet=it.lowercase()))}
    ChoiceRow("Movement",listOf("Float","Bounce"),spec.symbolMotion.replaceFirstChar {it.uppercase()}) {change(spec.copy(symbolMotion=it.lowercase()))}
    val colorLabels=mapOf("theme" to "Follow theme","custom" to "Custom colours","cycle" to "Colour cycle")
    ChoiceRow("Symbol colours",colorLabels.values.toList(),colorLabels.getValue(spec.symbolColors)) {label->change(spec.copy(symbolColors=colorLabels.entries.first {it.value==label}.key))}
    if(spec.symbolColors=="custom") {
        var first by remember(spec.symbolColor) {mutableStateOf(spec.symbolColor)}
        var second by remember(spec.symbolSecondary) {mutableStateOf(spec.symbolSecondary)}
        var invalid by remember {mutableStateOf(false)}
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            org.retros.console.theme.ConsoleTextField(first,{first=it;invalid=false},label={Text("Symbol colour hex")},singleLine=true,isError=invalid,modifier=Modifier.consoleTextNavigation().weight(1f))
            org.retros.console.theme.ConsoleTextField(second,{second=it;invalid=false},label={Text("Second colour hex")},singleLine=true,isError=invalid,modifier=Modifier.consoleTextNavigation().weight(1f))
        }
        ConsoleButton("Apply symbol colours",{
            if(listOf(first,second).all {Regex("#[0-9a-fA-F]{6}").matches(it)})change(spec.copy(symbolColor=first.uppercase(),symbolSecondary=second.uppercase())) else invalid=true
        })
        if(invalid)Text("Use # followed by six hexadecimal digits.",color=LocalTokens.current.error)
    }
    SettingSlider("Symbol density",spec.symbolCount.toFloat(),4f..28f,{change(spec.copy(symbolCount=it.toInt()))},"${spec.symbolCount}",increment=1f)
    SettingSlider("Symbol size",spec.symbolSize,0f..1f,{change(spec.copy(symbolSize=it))})
    SettingSlider("Glow",spec.symbolGlow,0f..1f,{change(spec.copy(symbolGlow=it))})
    SettingSlider("Symbol visibility",spec.symbolOpacity,0f..1f,{change(spec.copy(symbolOpacity=it))})
    SettingSlider("Rotation",spec.symbolRotation,0f..1f,{change(spec.copy(symbolRotation=it))})
    Text("Your connected companion inherits this background. Reduce motion, low-power mode or zero speed freezes the scene.",color=LocalTokens.current.muted,fontSize=12.sp)
}
