package org.retros.console

import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.theme.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class ThemePaletteTest {
    @Test fun mainColourCoordinatesSurfacesWithoutReplacingCustomHighlight() {
        listOf("#FF0000","#00FF00","#0000FF").forEachIndexed {channel,main ->
            val spec=ThemeSpec(name="Custom",accent=main,secondary="#AB72CD",radius=9,opacity=.7f,background="stars")
            val tokens=themeTokens(spec)
            assertEquals(hexColor(main),tokens.accent)
            assertEquals(hexColor("#AB72CD"),tokens.secondary)
            for(surface in listOf(tokens.background,tokens.panel,tokens.border)) {
                val rgb=listOf(surface.red,surface.green,surface.blue)
                assertTrue("Surface retained an unrelated hue for $main",rgb[channel]>rgb[(channel+1)%3] && rgb[channel]>rgb[(channel+2)%3])
            }
            assertEquals(.7f,tokens.panel.alpha,.005f)
            assertEquals(9f,tokens.radius.value,.001f)
            assertEquals(spec,ThemeSpec.parse(spec.json()))
        }
    }

    @Test fun neutralMainColoursGiveNeutralSurfacesInsteadOfBlue() {
        for(main in listOf("#000000","#808080","#FFFFFF")) {
            val t=themeTokens(ThemeSpec(accent=main))
            for(surface in listOf(t.background,t.panel,t.border)) {
                assertEquals(surface.red,surface.green,.0001f)
                assertEquals(surface.green,surface.blue,.0001f)
            }
        }
    }

    @Test fun customPaletteRetainsReadableTextAndFocusOverTranslucentPanels() {
        val levels=listOf(0,64,128,192,254,255)
        for(r in levels) for(g in levels) for(b in levels) for(highContrast in listOf(false,true)) {
            val spec=ThemeSpec(accent="#%02X%02X%02X".format(r,g,b),secondary="#FFFFFF",opacity=.5f,intensity=1f,highContrast=highContrast)
            val t=themeTokens(spec)
            // Worst overlap of the two ambient glows at their maximum opacity.
            val glow=t.accent.copy(alpha=.25f).compositeOver(t.secondary.copy(alpha=.22f).compositeOver(t.background))
            val panel=t.panel.compositeOver(glow)
            for(surface in listOf(t.background,glow,panel,t.elevated)) {
                assertTrue("Body contrast ${spec.accent}",contrastRatio(t.text,surface)>=4.5f)
                assertTrue("Secondary contrast ${spec.accent}",contrastRatio(t.muted,surface)>=4.5f)
                assertTrue("Accent-label contrast ${spec.accent}",contrastRatio(t.accentText,surface)>=4.5f)
                assertTrue("Highlight-label contrast ${spec.accent}",contrastRatio(t.secondaryText,surface)>=4.5f)
                assertTrue("Focus contrast ${spec.accent}",contrastRatio(t.focus,surface)>=3f)
            }
            assertTrue(contrastRatio(t.onAccent,t.accent)>=4.5f)
            assertTrue(contrastRatio(t.onAccent,t.primaryEnd)>=4.5f)
            assertTrue(contrastRatio(t.accentText,t.elevated)>=4.5f)
            assertTrue(contrastRatio(t.focus,t.elevated)>=3f)
            if(highContrast) assertTrue(contrastRatio(t.border,panel)>=3f)
        }
    }

    @Test fun changingHighlightVisiblyChangesSelectionAndFocusEvenWithStaticBackground() {
        for(highContrast in listOf(true,false)) {
            val spec=ThemeSpec(accent="#E86A9C",secondary="#00FF00",background="static",highContrast=highContrast)
            val green=themeTokens(spec)
            val blue=themeTokens(spec.copy(secondary="#0000FF"))
            assertEquals(green.panel,blue.panel)
            assertEquals(green.background,blue.background)
            assertTrue(green.elevated.green-blue.elevated.green>.10f)
            assertTrue(blue.elevated.blue-green.elevated.blue>.10f)
            assertNotEquals(green.primaryEnd,blue.primaryEnd)
            assertNotEquals(green.focus,blue.focus)
            for(colour in listOf("#110044","#222222","#FFFFFF")) {
                val t=themeTokens(spec.copy(secondary=colour))
                assertTrue(contrastRatio(t.focus,t.elevated)>=4.5f)
                assertTrue(contrastRatio(t.primaryEnd,t.onAccent)>=4.5f)
            }
        }
    }
}
