package org.retros.console.input

import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class NativeControllerProfilesTest {
    @Test fun calibratedTriggerDoesNotStickOnAtItsNegativeRestPosition() {
        val binding=PadBinding(axis=MotionEvent.AXIS_Z,center=-1f)
        val mapper=NativePadMapper(NativeControllerProfile("Analog triggers",mapOf("l2" to binding)))
        assertTrue(mapper.keys().isEmpty())
        mapper.motion(mapOf(MotionEvent.AXIS_Z to -1f));assertTrue(mapper.keys().isEmpty())
        mapper.motion(mapOf(MotionEvent.AXIS_Z to .5f));assertEquals(setOf(104),mapper.keys())
        mapper.clear();assertTrue(mapper.keys().isEmpty())
    }
    @Test fun profileRoundTripMapsEveryControlAndKeepsRightStickAnalog() {
        val bindings=NativeControllerProfiles.controls.associate {control->
            control.id to (control.key?.let {PadBinding(key=it)} ?: PadBinding(axis=if(control.id.startsWith("rx"))MotionEvent.AXIS_Z else MotionEvent.AXIS_RZ,sign=if(control.id.endsWith("-"))-1 else 1))
        }
        val profile=NativeControllerProfile("Test pad",bindings)
        assertEquals(profile,NativeControllerProfiles.parse(NativeControllerProfiles.encode(profile)))
        val mapper=NativePadMapper(profile)
        mapper.key(96,true);assertEquals(setOf(96),mapper.keys())
        mapper.motion(mapOf(MotionEvent.AXIS_Z to -.75f,MotionEvent.AXIS_RZ to .4f))
        assertEquals(-.75f,mapper.axis("rx",MotionEvent.AXIS_Z),.001f)
        assertEquals(.4f,mapper.axis("ry",MotionEvent.AXIS_RZ),.001f)
        mapper.clear();assertEquals(0f,mapper.axis("rx",MotionEvent.AXIS_Z),0f)
    }
    @Test fun defaultProfileAcceptsHatTriggersAndButtonsWithoutDuplicatingVirtualPads() {
        val mapper=NativePadMapper(null)
        mapper.key(108,true)
        mapper.motion(mapOf(MotionEvent.AXIS_HAT_X to -1f,MotionEvent.AXIS_BRAKE to 1f,MotionEvent.AXIS_GAS to 1f))
        assertEquals(setOf(108,104,105),mapper.keys())
        assertEquals(-1f,mapper.hat(MotionEvent.AXIS_HAT_X),0f)
        mapper.clear();assertTrue(mapper.keys().isEmpty());assertEquals(0f,mapper.hat(MotionEvent.AXIS_HAT_X),0f)
    }
    @Test fun invalidOrUnknownBindingsAreRejected() {
        assertTrue(runCatching {PadBinding(key=96,axis=0)}.isFailure)
        assertTrue(runCatching {PadBinding(axis=0,center=Float.NaN)}.isFailure)
        assertTrue(runCatching {NativeControllerProfiles.encode(NativeControllerProfile("Bad",mapOf("unknown" to PadBinding(key=96))))}.isFailure)
    }
    @Test fun alternateRightStickAndDigitalOnlySteeringWorkWithoutTakingOverARealStick() {
        val mapper=NativePadMapper(null)
        mapper.motion(mapOf(MotionEvent.AXIS_RX to .6f,MotionEvent.AXIS_RY to -.4f,MotionEvent.AXIS_HAT_X to -1f))
        assertEquals(.6f,mapper.axis("rx",MotionEvent.AXIS_Z),.001f)
        assertEquals(-.4f,mapper.axis("ry",MotionEvent.AXIS_RZ),.001f)
        assertEquals(-1f,mapper.axis("lx",MotionEvent.AXIS_X),0f)
        mapper.motion(mapOf(MotionEvent.AXIS_X to 0f,MotionEvent.AXIS_HAT_X to -1f))
        assertEquals(0f,mapper.axis("lx",MotionEvent.AXIS_X),0f)
        mapper.clear();mapper.key(22,true)
        assertEquals(1f,mapper.axis("lx",MotionEvent.AXIS_X),0f)
    }
    @Test fun triggerPressureAndCustomMenuKeysStayIndependentOfDigitalThreshold() {
        val mapper=NativePadMapper(NativeControllerProfile("Custom",mapOf("l2" to PadBinding(axis=MotionEvent.AXIS_Z,center=-1f),"south" to PadBinding(key=188))))
        mapper.motion(mapOf(MotionEvent.AXIS_Z to .2f))
        assertEquals(.6f,mapper.trigger(true),.001f)
        assertEquals(96,mapper.canonicalKey(188))
        assertNull(mapper.canonicalKey(189))
        mapper.clear();assertEquals(0f,mapper.trigger(true),0f)
    }
    @Test fun customDpadAxesNavigateDialogsEvenWithANeutralAnalogueStick() {
        val mapper=NativePadMapper(NativeControllerProfile("Custom D-pad",mapOf(
            "right" to PadBinding(axis=MotionEvent.AXIS_Z),
            "up" to PadBinding(axis=MotionEvent.AXIS_RZ,sign=-1),
            "lx+" to PadBinding(axis=MotionEvent.AXIS_X),"lx-" to PadBinding(axis=MotionEvent.AXIS_X,sign=-1))))
        mapper.motion(mapOf(MotionEvent.AXIS_Z to 1f,MotionEvent.AXIS_RZ to -1f,MotionEvent.AXIS_X to 0f))
        assertEquals(1f to -1f,mapper.menuAxes())
        mapper.clear();assertEquals(0f to 0f,mapper.menuAxes())
    }
    @Test fun savedHatProfileSelectsPlayerAndMovesPauseFocusWithoutSteeringGameplay() {
        val profile=NativeControllerProfile("Hat and sticks",mapOf(
            "right" to PadBinding(axis=MotionEvent.AXIS_HAT_X),
            "left" to PadBinding(axis=MotionEvent.AXIS_HAT_X,sign=-1),
            "lx+" to PadBinding(axis=MotionEvent.AXIS_X),
            "lx-" to PadBinding(axis=MotionEvent.AXIS_X,sign=-1)))
        val mapper=NativePadMapper(NativeControllerProfiles.parse(NativeControllerProfiles.encode(profile)))
        val router=org.retros.console.emulation.runtime.NativeInputRouter(setOf(19,20,21,22,96,97))
        router.updateGamepads(setOf(41,42))
        mapper.motion(mapOf(MotionEvent.AXIS_HAT_X to 1f,MotionEvent.AXIS_X to 0f))
        mapper.keys().forEach {router.gamepadKey(41,it,true)}
        router.gamepadMotion(41,mapper.axis("lx",MotionEvent.AXIS_X),0f,mapper.hat(MotionEvent.AXIS_HAT_X),0f)
        assertEquals(41,router.snapshot().assignedGamepadId)
        assertEquals(0f,router.snapshot().axisX,0f)
        assertEquals(1f to 0f,mapper.menuAxes())
        mapper.motion(mapOf(MotionEvent.AXIS_HAT_X to 0f,MotionEvent.AXIS_X to 0f))
        assertEquals(0f to 0f,mapper.menuAxes())
    }
    @Test fun axisBoundConfirmAndBackClickOnceOnReleaseAndCannotRemainLatchedAcrossWindows() {
        val mapper=NativePadMapper(NativeControllerProfile("Axis buttons",mapOf(
            "south" to PadBinding(axis=MotionEvent.AXIS_LTRIGGER),
            "east" to PadBinding(axis=MotionEvent.AXIS_RTRIGGER),
            "west" to PadBinding(axis=MotionEvent.AXIS_Z))))
        val clicks=NativeMenuAxisClicks()
        val defaults=ControllerConfig()
        mapper.motion(mapOf(MotionEvent.AXIS_LTRIGGER to 1f))
        assertEquals(setOf(96),mapper.menuAxisButtons(defaults))
        repeat(3){assertTrue(clicks.update(mapper.menuAxisButtons(defaults)).isEmpty())}
        mapper.motion(mapOf(MotionEvent.AXIS_LTRIGGER to 0f))
        assertEquals(setOf(96),clicks.update(mapper.menuAxisButtons(defaults)))
        assertTrue(clicks.update(mapper.menuAxisButtons(defaults)).isEmpty())
        mapper.motion(mapOf(MotionEvent.AXIS_RTRIGGER to 1f));clicks.update(mapper.menuAxisButtons(defaults))
        clicks.reset();mapper.clear()
        assertTrue(clicks.update(mapper.menuAxisButtons(defaults)).isEmpty())
        val alternate=ControllerConfig(confirm=99,back=100)
        mapper.motion(mapOf(MotionEvent.AXIS_Z to 1f))
        assertEquals(setOf(99),mapper.menuAxisButtons(alternate))
        assertTrue(clicks.update(mapper.menuAxisButtons(alternate)).isEmpty())
        mapper.motion(emptyMap())
        assertEquals(setOf(99),clicks.update(mapper.menuAxisButtons(alternate)))
    }
}
