package org.retros.console

import android.view.Display
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.frontend.frontendInsets
import org.retros.console.frontend.presentationDisplay
import org.retros.console.display.preferredDisplay
import org.retros.console.frontend.displayOrientation
import org.retros.console.display.DisplayOutput

class DisplayInsetsTest {
    @Test fun onlyAffectedExternalTouchControlsUseThePhoneDensityForTheUnreachableEdge() {
        fun edge(external:Boolean=true,firmware:Boolean=true,touch:Boolean=true,cutout:Int=83,density:Float=4f,mode:Int?=2)=
            org.retros.console.frontend.externalControlEdgePx(external,firmware,touch,cutout,density,mode)
        assertEquals(96,edge())
        assertEquals(72,edge(density=3f))
        assertEquals(0,edge(external=false))
        assertEquals(0,edge(firmware=false))
        assertEquals(0,edge(touch=false))
        assertEquals(0,edge(cutout=0))
        assertEquals(0,edge(density=Float.NaN))
        assertEquals(0,edge(mode=0))
        assertEquals(96,edge(mode=null))
        assertEquals(96,edge(mode=1))
    }
    @Test fun externalCutoutCorrectionPreservesOverlappingSystemBarsAndKeyboard() {
        val safeDrawing=WindowInsets(0,83,0,280)
        val bars=WindowInsets(0,24,0,48)
        val ime=WindowInsets(0,0,0,280)
        val density=Density(1f)
        val external=frontendInsets(true,safeDrawing,bars,ime)
        assertEquals(24,external.getTop(density))
        assertEquals(280,external.getBottom(density))
        val phone=frontendInsets(false,safeDrawing,bars,ime)
        assertEquals(83,phone.getTop(density))
        assertEquals(280,phone.getBottom(density))
    }
    @Test fun everyPresentationOutputUsesTheFullScreenWhileThePhoneRetainsProtection() {
        assertTrue(presentationDisplay(10,Display.FLAG_PRESENTATION))
        assertTrue(presentationDisplay(1,Display.FLAG_PRESENTATION or Display.FLAG_SECURE))
        assertFalse(presentationDisplay(Display.DEFAULT_DISPLAY,Display.FLAG_PRESENTATION))
        assertFalse(presentationDisplay(10,0))
    }
    @Test fun outputPreferenceSurvivesDisconnectionWithoutUsingStaleDisplayIds() {
        val outputs=listOf(DisplayOutput(10,"TV"),DisplayOutput(11,"Monitor"))
        assertEquals(0,preferredDisplay("phone",10,outputs))
        assertEquals(11,preferredDisplay("auto",11,outputs))
        assertEquals(10,preferredDisplay("auto",0,outputs.reversed()))
        assertEquals(0,preferredDisplay("external:TV",10,emptyList()))
        assertEquals(12,preferredDisplay("external:TV",0,listOf(DisplayOutput(12,"Monitor"))))
        assertEquals(12,preferredDisplay("external:TV",0,listOf(DisplayOutput(12,"TV"))))
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,displayOrientation("auto"))
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,displayOrientation("landscape"))
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,displayOrientation("portrait"))
    }
}
