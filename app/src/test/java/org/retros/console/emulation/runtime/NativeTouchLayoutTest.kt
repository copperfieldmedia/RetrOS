package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test

class NativeTouchLayoutTest {
    @Test fun arcadeAndNeoGeoUseThePinnedMameStandardButtonOrder() {
        assertEquals(listOf(0,8,1,9,10,11),NativeTouchLayout.face("arcade").map {it.bit})
        assertEquals(listOf(0,8,1,9),NativeTouchLayout.face("neogeo").map {it.bit})
    }
    @Test fun expandedSystemsExposeTheirActualControlsAndSeparateDsUtilities() {
        assertEquals(setOf("×","○","□","△"),NativeTouchLayout.face("psp").map {it.label}.toSet())
        assertEquals(listOf("L" to 12,"R" to 13),NativeTouchLayout.shoulders("dreamcast"))
        assertEquals(listOf("L" to 10,"R" to 11),NativeTouchLayout.shoulders("nds"))
        assertEquals(listOf("Mic" to 14,"Lid" to -5,"Swap" to 15),NativeTouchLayout.utilities("nds"))
        assertFalse(NativeTouchLayout.analog("nds"))
        assertEquals(8,NativeTouchLayout.face("wii-sideways").single {it.label=="2"}.bit)
        assertEquals(0,NativeTouchLayout.face("wii-sideways").single {it.label=="1"}.bit)
        assertEquals(setOf("A","B","X","Y"),NativeTouchLayout.face("wii-classic").map {it.label}.toSet())
    }
    @Test fun analogSticksClampToCircleAndN64UsesIndependentCButtons() {
        val diagonal=NativeTouchLayout.stick(2f,2f)
        assertEquals(.7071f,diagonal.first,.001f);assertEquals(.7071f,diagonal.second,.001f)
        assertEquals(0f to 0f,NativeTouchLayout.stick(Float.NaN,1f))
        assertEquals(listOf("L" to 10,"R" to 11,"Z" to 12),NativeTouchLayout.shoulders("n64"))
        assertEquals(listOf("L" to 2,"R" to 13,"Z" to 12),NativeTouchLayout.shoulders("n64",true))
        assertTrue(NativeTouchLayout.face("n64").filter {it.label.startsWith("C")}.all {it.bit<0})
    }
    @Test fun upstreamMegaDriveMappingIncludesAllSixButtons() {
        assertEquals(mapOf("A" to 0,"B" to 8,"C" to 11,"X" to 1,"Y" to 9,"Z" to 10),NativeTouchLayout.face("megadrive").associate {it.label to it.bit})
    }
    @Test fun handheldAndSnesLayoutsContainTheirActualControls() {
        assertEquals(setOf("A","B"),NativeTouchLayout.face("gba").map {it.label}.toSet())
        assertEquals(listOf("L" to 10,"R" to 11),NativeTouchLayout.shoulders("gba"))
        assertEquals(setOf("A","B","X","Y"),NativeTouchLayout.face("snes").map {it.label}.toSet())
        assertTrue(NativeTouchLayout.shoulders("gb").isEmpty())
    }
    @Test fun slidingDpadSupportsDiagonalsAndReleasesOutsideThePad() {
        assertEquals((1 shl 4) or (1 shl 6),NativeTouchLayout.direction(-.8f,-.7f))
        assertEquals(1 shl 7,NativeTouchLayout.direction(.8f,.1f))
        assertEquals(0,NativeTouchLayout.direction(0f,0f));assertEquals(0,NativeTouchLayout.direction(1.2f,0f))
        assertEquals(0,NativeTouchLayout.direction(Float.NaN,0f))
    }
}
