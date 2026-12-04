package org.retros.console

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.theme.contrastRatio
import org.retros.console.theme.contrastingInk
import org.retros.console.theme.readableColour

/** Contrast is measured against the actual accent fill, including custom colours. */
class ThemeContrastTest {
    @Test(timeout=1_000) fun readableColourTerminatesAtRgbRoundingAndOnLightSurfaces() {
        for(surface in listOf(Color(0xFF757575),Color.White)) {
            assertTrue(contrastRatio(readableColour(Color(0xFFF0F0F0),surface),surface)>=4.5f)
        }
    }
    @Test fun midGrayDoesNotKeepLowContrastWhiteButtonText() {
        val fill = Color(0xFF808080)
        assertTrue(contrastRatio(fill, Color.White) < 4.5f)
        assertTrue(contrastRatio(fill, contrastingInk(fill)) >= 4.5f)
        assertNotEquals(Color.White, contrastingInk(fill))
    }

    @Test fun customRgbPaletteRetainsReadablePrimaryActions() {
        // Sample dark/light extremes and intermediate channels rather than only
        // the shipped palettes. This includes the light/dark decision boundary.
        val values = listOf(0, 32, 64, 96, 112, 128, 144, 160, 192, 224, 255)
        for (r in values) for (g in values) for (b in values) {
            val fill = Color(r, g, b)
            assertTrue("Unreadable primary text for RGB($r,$g,$b)", contrastRatio(fill, contrastingInk(fill)) >= 4.5f)
        }
    }

    @Test fun contrastCalculationIsSymmetricAndMatchesKnownExtremes() {
        assertEquals(21f, contrastRatio(Color.Black, Color.White), .001f)
        assertEquals(1f, contrastRatio(Color.Black, Color.Black), .001f)
        assertEquals(contrastRatio(Color.Red, Color.Blue), contrastRatio(Color.Blue, Color.Red), .001f)
    }
}
