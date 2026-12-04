package org.retros.console

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.theme.*
import org.retros.console.transfer.companionPalette
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class CompanionPaletteTest {
    @Test fun onlyBoundedPresentationRolesAreExported() {
        val data=companionPalette(ThemeSpec(name="Private custom title",accent="#201040",radius=28))
        assertEquals(setOf("version","radius","accent","accentText","onAccent","secondaryText","background","panel","raised","line","text","muted","focus","ambient"),data.keys().asSequence().toSet())
        assertEquals(1,data.getInt("version"));assertEquals(28,data.getInt("radius"))
        assertFalse(data.toString().contains("Private custom title"))
        data.keys().asSequence().filter {it !in setOf("version","radius","ambient")}.forEach {assertTrue(Regex("#[0-9A-F]{6}").matches(data.getString(it)))}
        val ambient=data.getJSONObject("ambient")
        assertEquals(setOf("version","style","accent","secondary","intensity","speed","reducedMotion","lowPower","panelOpacity","panelBase","symbolSet","symbolMotion","symbolColors","symbolColor","symbolSecondary","symbolCount","symbolSize","symbolGlow","symbolOpacity","symbolRotation","studio"),ambient.keys().asSequence().toSet())
    }
    @Test fun desktopPaletteUsesTheSameResolvedOpaqueSurfacesAndReadableInk() {
        for(spec in ThemeSpec.presets+listOf(ThemeSpec(accent="#000000",secondary="#000000",opacity=.5f),ThemeSpec(accent="#C82A71",highContrast=true,radius=0))) {
            val tokens=themeTokens(spec);val data=companionPalette(spec)
            assertEquals(tokens.panel.compositeOver(tokens.background).toArgb() and 0xFFFFFF,data.getString("panel").drop(1).toInt(16))
            for(surface in listOf("background","panel","raised"))for(ink in listOf("text","muted","accentText","secondaryText"))
                assertTrue("$surface/$ink",contrastRatio(hexColor(data.getString(surface)),hexColor(data.getString(ink)))>=4.45f)
            assertTrue(contrastRatio(hexColor(data.getString("accent")),hexColor(data.getString("onAccent")))>=4.45f)
        }
    }
}
