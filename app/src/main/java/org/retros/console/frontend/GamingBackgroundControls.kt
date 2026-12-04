package org.retros.console.frontend

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import org.retros.console.theme.*

@Composable fun GamingBackgroundControls(spec: ThemeSpec,change: (ThemeSpec)->Unit,onColour: (Int,String)->Unit) {
    ChoiceRow("Symbols",listOf("Mixed","Consoles","Games"),spec.symbolSet.replaceFirstChar {it.uppercase()}) {change(spec.copy(symbolSet=it.lowercase()))}
    ChoiceRow("Movement",listOf("Float","Bounce"),spec.symbolMotion.replaceFirstChar {it.uppercase()}) {change(spec.copy(symbolMotion=it.lowercase()))}
    val colorLabels=mapOf("theme" to "Follow theme","custom" to "Custom colours","cycle" to "Colour cycle")
    ChoiceRow("Symbol colours",colorLabels.values.toList(),colorLabels.getValue(spec.symbolColors)) {label->change(spec.copy(symbolColors=colorLabels.entries.first {it.value==label}.key))}
    if(spec.symbolColors=="custom") {
        ColourWheelEditor(listOf("First symbol colour" to spec.symbolColor, "Second symbol colour" to spec.symbolSecondary), onApply=onColour)
    }
    SettingSlider("Symbol density",spec.symbolCount.toFloat(),4f..28f,{change(spec.copy(symbolCount=it.toInt()))},"${spec.symbolCount}",increment=1f)
    SettingSlider("Symbol size",spec.symbolSize,0f..1f,{change(spec.copy(symbolSize=it))})
    SettingSlider("Glow",spec.symbolGlow,0f..1f,{change(spec.copy(symbolGlow=it))})
    SettingSlider("Symbol visibility",spec.symbolOpacity,0f..1f,{change(spec.copy(symbolOpacity=it))})
    SettingSlider("Rotation",spec.symbolRotation,0f..1f,{change(spec.copy(symbolRotation=it))})
    Text("Your connected companion inherits this background. Reduce motion, low-power mode or zero speed freezes the scene.",color=LocalTokens.current.muted,fontSize=12.sp)
}
