package org.retros.console.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private fun surfaceTone(accent: Color, light: Float, saturationScale: Float): Color {
    val highest=maxOf(accent.red,accent.green,accent.blue)
    val lowest=minOf(accent.red,accent.green,accent.blue)
    val chroma=highest-lowest
    val lightness=(highest+lowest)/2f
    val hue=when {
        chroma<.0001f -> 0f
        highest==accent.red -> ((accent.green-accent.blue)/chroma).mod(6f)*60f
        highest==accent.green -> ((accent.blue-accent.red)/chroma+2f)*60f
        else -> ((accent.red-accent.green)/chroma+4f)*60f
    }
    val saturation=if(chroma<.0001f) 0f else chroma/(1f-abs(2f*lightness-1f))
    return Color.hsl(hue,(saturation*saturationScale).coerceIn(0f,1f),light)
}

fun themeTokens(spec: ThemeSpec): ConsoleTokens {
    val accent=hexColor(spec.accent)
    val secondary=hexColor(spec.secondary)
    fun tone(light: Float, saturationScale: Float)=surfaceTone(accent,light,saturationScale)
    // Keep even maximum white-glow overlap dark enough for readable light ink.
    val background=tone(.048f,.24f)
    val panel=tone(.115f,.24f).copy(alpha=spec.opacity)
    val elevated=lerp(tone(.181f,.34f),surfaceTone(secondary,.19f,.78f),.60f)
    // Text also sits directly on the ambient background. Cover its brightest
    // overlap as well as translucent panels and solid elevated controls.
    val glowIntensity=if(spec.background=="static") 0f else spec.intensity*if(spec.background=="gaming") .3f else 1f
    val ambient=accent.copy(alpha=.25f*glowIntensity).compositeOver(secondary.copy(alpha=.22f*glowIntensity).compositeOver(background))
    // Symbol colours may be custom or cycling. White is the worst-case bound;
    // group opacity limits accumulated overlap independently of symbol count.
    val backdrop=if(spec.background=="gaming")Color.White.copy(alpha=.30f*spec.symbolOpacity*spec.intensity).compositeOver(ambient) else ambient
    val renderedPanel=panel.compositeOver(backdrop)
    val readableSurface=listOf(backdrop,renderedPanel,elevated).maxBy {it.luminance()}
    return ConsoleTokens(
        accent=accent,secondary=secondary,
        background=background,panel=panel,elevated=elevated,
        border=if(spec.highContrast) readableColour(tone(.78f,.30f),readableSurface) else tone(.31f,.19f),
        text=readableColour(tone(.965f,.14f),readableSurface),muted=readableColour(tone(if(spec.highContrast) .90f else .78f,.13f),readableSurface),
        radius=spec.radius.dp,readableSurface=readableSurface
    )
}
