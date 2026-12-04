package org.retros.console

import android.view.InputDevice
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.input.*

class TouchControlsTest {
    @Test fun emptyResumeSnapshotReplacesPreviouslyConnectedDevices() {
        val pad=PhysicalControllers.Device(7,"Generic pad",InputDevice.SOURCE_GAMEPAD,false)
        var visible=PhysicalControllers.snapshot(listOf(pad))
        assertEquals(listOf("Generic pad"),visible.values.toList())
        visible=PhysicalControllers.snapshot(emptyList())
        assertTrue(visible.isEmpty())
        assertEquals(setOf(9),PhysicalControllers.snapshot(listOf(pad.copy(id=9))).keys)
    }
    @Test fun controllerDetectionRejectsVirtualDevicesAndOrdinaryTouchMouseOrRemotes() {
        assertTrue(PhysicalControllers.isGamepad(InputDevice.SOURCE_GAMEPAD,false))
        assertTrue(PhysicalControllers.isGamepad(InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_KEYBOARD,false))
        assertFalse(PhysicalControllers.isGamepad(InputDevice.SOURCE_GAMEPAD,true))
        listOf(InputDevice.SOURCE_TOUCHSCREEN,InputDevice.SOURCE_MOUSE,InputDevice.SOURCE_KEYBOARD,InputDevice.SOURCE_DPAD).forEach {
            assertFalse(PhysicalControllers.isGamepad(it,false))
        }
    }
    @Test fun unsupportedAndTimedRuntimesAreNotPresentedAsConnectionAutomation() {
        assertEquals(TouchHideMode.CONNECTION,TouchControls.guide("retroarch64")?.mode)
        assertEquals(TouchHideMode.CONNECTION,TouchControls.guide("nethersx2")?.mode)
        assertEquals(TouchHideMode.IDLE,TouchControls.guide("ppssppgold")?.mode)
        assertEquals(TouchHideMode.MANUAL,TouchControls.guide("dolphin")?.mode)
        assertNull(TouchControls.guide("future-runtime"))
    }
}
