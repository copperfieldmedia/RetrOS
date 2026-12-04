package org.retros.console

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.interfaceScaleRange
import org.retros.console.frontend.CentredSliderRange
import org.retros.console.frontend.WheelColour
import org.retros.console.input.ColourWheelStick

class ColourWheelTest {
    @Test fun importedColoursRetainTheirExactRgbAcrossAllSectorsAndBrightnesses() {
        val channels = listOf(0, 1, 17, 63, 127, 128, 203, 254, 255)
        for (r in channels) for (g in channels) for (b in channels) {
            val hex = "#%02X%02X%02X".format(r, g, b)
            assertEquals(hex, hex, WheelColour.fromHex(hex).hex())
        }
    }

    @Test fun discAndBrightnessArcReachTheEntireGamut() {
        val white = WheelColour.fromHex("#FFFFFF")
        val green = white.position(WheelColour.unitAt(120f) * 3f)
        assertEquals("#00FF00", green.hex())
        assertEquals("#008000", green.shade(.5f).hex())
        assertEquals("#000000", green.shade(-.1f).hex())
        assertEquals("#FFFFFF", green.position(Offset.Zero).hex())
        for (value in listOf(0f, .01f, .25f, .5f, .75f, .99f, 1f)) {
            val point = WheelColour.unitAt(WheelColour.ARC_START + WheelColour.ARC_SWEEP * value)
            assertEquals(value, WheelColour.arcValue(point), .00001f)
        }
    }

    @Test fun leftStickIsQuietAtRestAndDiagonalMotionHasTheSameTopSpeed() {
        assertEquals(Offset.Zero, ColourWheelStick.velocity(Offset(.08f, -.10f)))
        assertEquals(1.45f, ColourWheelStick.velocity(Offset(1f, 1f)).getDistance(), .00001f)
        val gentle = ColourWheelStick.velocity(Offset(.40f, 0f))
        assertTrue(gentle.x in .01f.. .12f)
        assertEquals(0f, gentle.y, 0f)
    }

    @Test fun uiSizePutsOneHundredPercentAtThePhysicalMidpoint() {
        val track = CentredSliderRange(interfaceScaleRange, 1f)
        assertEquals(.75f, track.value(0f), 0f)
        assertEquals(.5f, track.position(1f), 0f)
        assertEquals(1f, track.value(.5f), 0f)
        assertEquals(2f, track.value(1f), 0f)
        for (percent in 75..200 step 5) {
            val scale = percent / 100f
            assertEquals(scale, track.value(track.position(scale)), .00001f)
        }
    }
}
