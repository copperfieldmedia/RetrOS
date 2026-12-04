package org.retros.console.emulation.runtime

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import org.retros.console.emulation.catalog.CoreOptionSchema
import org.retros.console.frontend.ActionStrip
import org.retros.console.frontend.SelectionDialog
import org.retros.console.input.ControllerBindings
import org.retros.console.theme.ConsoleButton
import org.retros.console.theme.LocalTokens

@Composable internal fun ThreeDsScreenPanel(
    schema: CoreOptionSchema, values: Map<String,String>, shortcut: Set<Int>, confirm: String, change: (String,String)->Unit
) {
    var editing by remember { mutableStateOf<String?>(null) }
    Text("3DS screens")
    ActionStrip {
        val keys = if (values["citra_layout_option"] == "picture_in_picture")
            listOf("citra_layout_option", "citra_pip_corner", "citra_pip_width") else listOf("citra_layout_option")
        keys.forEach { key ->
            val option = schema.byKey.getValue(key)
            val label = when(key) { "citra_pip_corner" -> "Corner"; "citra_pip_width" -> "Size"; else -> "Layout" }
            ConsoleButton("$label · "+option.displayValue(values[key] ?: option.defaultValue), { editing=key }, compact=true)
        }
    }
    Text(if (shortcut.isEmpty()) "Set a touchscreen shortcut in Settings → Controllers."
        else shortcut.joinToString(" + ",transform=ControllerBindings::label)+" switches touchscreen focus. Move either stick and hold $confirm to touch.",
        color=LocalTokens.current.secondaryText)
    editing?.let { key ->
        val option = schema.byKey.getValue(key)
        SelectionDialog(option.label,option.choices.map { it to option.displayValue(it) },values[key] ?: option.defaultValue,
            { chosen -> change(key,chosen); editing=null },{ editing=null })
    }
}
