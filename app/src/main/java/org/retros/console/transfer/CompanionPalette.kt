package org.retros.console.transfer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import org.json.JSONObject
import org.retros.console.theme.ThemeSpec
import org.retros.console.theme.themeTokens

/** An explicit presentation-only allowlist. No account, library or custom theme-name data. */
fun companionPalette(spec: ThemeSpec): JSONObject {
    val t=themeTokens(spec)
    fun hex(color: Color)="#%06X".format(color.toArgb() and 0xFFFFFF)
    return JSONObject().put("version",1).put("radius",spec.radius)
        .put("accent",hex(t.accent)).put("accentText",hex(t.accentText)).put("onAccent",hex(t.onAccent))
        .put("secondaryText",hex(t.secondaryText)).put("background",hex(t.background))
        .put("panel",hex(t.panel.compositeOver(t.background))).put("raised",hex(t.elevated))
        .put("line",hex(t.border)).put("text",hex(t.text)).put("muted",hex(t.muted)).put("focus",hex(t.focus))
        .put("ambient",JSONObject().put("version",1).put("style",spec.background).put("accent",spec.accent).put("secondary",spec.secondary)
            .put("intensity",spec.intensity).put("speed",spec.speed).put("reducedMotion",spec.reducedMotion).put("lowPower",spec.lowPower).put("panelOpacity",spec.opacity).put("panelBase",hex(t.panel))
            .put("symbolSet",spec.symbolSet).put("symbolMotion",spec.symbolMotion).put("symbolColors",spec.symbolColors).put("symbolColor",spec.symbolColor).put("symbolSecondary",spec.symbolSecondary)
            .put("symbolCount",spec.symbolCount).put("symbolSize",spec.symbolSize).put("symbolGlow",spec.symbolGlow).put("symbolOpacity",spec.symbolOpacity).put("symbolRotation",spec.symbolRotation).put("studio",spec.studio.copy(selectionMode="manual",selectedPacks=org.retros.console.theme.StudioIcons.resolve(spec.studio,org.retros.console.theme.StudioContextState.value)).json()))
}
