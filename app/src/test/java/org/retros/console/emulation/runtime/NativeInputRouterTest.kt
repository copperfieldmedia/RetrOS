package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test

class NativeInputRouterTest {
    private val keys = setOf(19, 20, 21, 22, 66, 96, 97, 108, 109)
    private fun router() = NativeInputRouter(keys).apply { updateGamepads(setOf(10, 20)) }

    @Test fun firstMeaningfulGamepadEventSelectsPlayerOne() {
        val input = router()
        input.gamepadKey(20, 96, false)
        input.gamepadMotion(20, .35f, -.35f)
        input.gamepadMotion(10, 0f, 0f)
        assertNull(input.snapshot().assignedGamepadId)
        input.gamepadMotion(20, -.36f, .2f)
        assertEquals(20, input.snapshot().assignedGamepadId)
        assertEquals(-.36f, input.snapshot().axisX, 0f)
        input.gamepadKey(10, 96, true)
        assertEquals(20, input.snapshot().assignedGamepadId)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
    }

    @Test fun secondaryPadCannotAddButtonsReleaseButtonsOrReplaceAxes() {
        val input = router()
        input.gamepadKey(10, 96, true)
        input.gamepadMotion(10, -1f, .8f)
        val playerOne = input.snapshot()
        assertTrue(input.gamepadKey(20, 97, true))
        input.gamepadKey(20, 96, false)
        input.gamepadMotion(20, 0f, 0f)
        input.gamepadMotion(20, 1f, -1f)
        assertEquals(playerOne, input.snapshot())
        input.gamepadKey(10, 96, false)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
        assertEquals(-1f, input.snapshot().axisX, 0f)
    }

    @Test fun discoveryAndUnplugClearOnlyTheAffectedGamepad() {
        val input = router()
        input.gamepadKey(10, 96, true)
        input.gamepadMotion(10, 1f, 0f)
        input.gamepadKey(20, 97, true)
        input.removeDevice(20)
        assertEquals(setOf(96), input.snapshot().pressedKeys)
        assertEquals(1f, input.snapshot().axisX, 0f)
        input.updateGamepads(setOf(20))
        assertNull(input.snapshot().assignedGamepadId)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
        assertEquals(0f, input.snapshot().axisX, 0f)
        assertFalse(input.gamepadKey(10, 96, true))
        input.gamepadKey(20, 97, false)
        input.gamepadMotion(20, 0f, 0f)
        assertNull(input.snapshot().assignedGamepadId)
        input.gamepadKey(20, 96, true)
        assertEquals(20, input.snapshot().assignedGamepadId)
        assertEquals(setOf(96), input.snapshot().pressedKeys)
    }

    @Test fun preferredConnectedDeviceWinsWithoutAnotherPadClaiming() {
        val input = NativeInputRouter(keys, preferredGamepadId = 20)
        input.updateGamepads(setOf(10, 20))
        assertEquals(20, input.snapshot().assignedGamepadId)
        input.gamepadKey(10, 96, true)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
        input.removeDevice(20)
        assertNull(input.snapshot().assignedGamepadId)
        input.gamepadMotion(10, 1f, 0f)
        assertEquals(10, input.snapshot().assignedGamepadId)
        input.updateGamepads(setOf(10, 20))
        assertEquals(10, input.snapshot().assignedGamepadId) // Reconnect never steals a live assignment.
    }

    @Test fun keyboardTouchAndGamepadMaintainIndependentHeldState() {
        val input = router()
        input.keyboardKey(-1, 66, true)
        input.keyboardKey(40, 96, true)
        input.touchButton(8, true)
        assertNull(input.snapshot().assignedGamepadId)
        input.gamepadKey(10, 96, true)
        input.keyboardKey(40, 96, false)
        assertEquals(setOf(96), input.snapshot().gamepadKeys)
        assertEquals(setOf(66), input.snapshot().keyboardKeys)
        assertEquals(setOf(66, 96), input.snapshot().pressedKeys)
        input.gamepadKey(10, 96, false)
        assertEquals(1 shl 8, input.snapshot().touchBits)
        input.touchButton(8, false)
        assertEquals(setOf(66), input.snapshot().pressedKeys)
        input.removeDevice(-1)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
    }

    @Test fun sharedKeyAcrossKeyboardsIsNotReleasedByTheOtherKeyboard() {
        val input = router()
        input.keyboardKey(40, 96, true)
        input.keyboardKey(41, 96, true)
        input.keyboardKey(40, 96, false)
        assertEquals(setOf(96), input.snapshot().keyboardKeys)
        input.removeDevice(41)
        assertTrue(input.snapshot().keyboardKeys.isEmpty())
    }

    @Test fun releaseAllClearsSecondaryStateButPreservesPlayerOneAcrossMenus() {
        val input = router()
        input.gamepadKey(10, 96, true)
        input.gamepadMotion(10, -1f, 1f)
        input.gamepadKey(20, 97, true)
        input.gamepadMotion(20, 1f, -1f)
        input.keyboardKey(40, 66, true)
        input.touchButton(3, true)
        input.releaseAll()
        val cleared = input.snapshot()
        assertEquals(10, cleared.assignedGamepadId)
        assertTrue(cleared.pressedKeys.isEmpty())
        assertEquals(0, cleared.touchBits)
        assertEquals(0f, cleared.axisX, 0f)
        assertEquals(0f, cleared.axisY, 0f)
        input.gamepadKey(20, 96, true)
        assertEquals(cleared, input.snapshot())
        input.removeDevice(10)
        input.gamepadKey(20, 96, true)
        assertEquals(setOf(96), input.snapshot().pressedKeys) // Earlier B state was cleared.
        assertEquals(0f, input.snapshot().axisX, 0f)
    }

    @Test fun unlistedAndVirtualGamepadsCannotAllocateOrAssignInput() {
        val input = router()
        input.updateGamepads(setOf(-1, 10, 20))
        assertEquals(setOf(10, 20), input.snapshot().allowedGamepadIds)
        for (id in listOf(-1, -50, 999, Int.MAX_VALUE)) {
            assertFalse(input.gamepadKey(id, 96, true))
            assertFalse(input.gamepadMotion(id, 1f, 1f))
        }
        assertFalse(input.gamepadKey(10, 0, true))
        assertFalse(input.gamepadKey(10, 999, true))
        assertNull(input.snapshot().assignedGamepadId)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
    }

    @Test fun hatsTakePriorityOverSticksAndInvalidAxesCannotClaimAController() {
        val input = router()
        input.gamepadMotion(20, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN)
        assertNull(input.snapshot().assignedGamepadId)
        input.gamepadMotion(10, .8f, -.9f, -1f, 1f)
        assertEquals(-1f, input.snapshot().axisX, 0f)
        assertEquals(1f, input.snapshot().axisY, 0f)
        input.gamepadMotion(10, 100f, -100f, .1f, -.1f)
        assertEquals(1f, input.snapshot().axisX, 0f)
        assertEquals(-1f, input.snapshot().axisY, 0f)
        input.gamepadMotion(10, Float.NaN, Float.NEGATIVE_INFINITY)
        assertEquals(0f, input.snapshot().axisX, 0f)
        assertEquals(0f, input.snapshot().axisY, 0f)
    }

    @Test fun remappingReleasesOldValuesAndKeepsAssignmentAndAllowedDevices() {
        val input = router()
        input.gamepadKey(20, 96, true)
        input.gamepadMotion(20, -1f, 0f)
        input.touchButton(8, true)
        input.keyboardKey(40, 66, true)
        input.configure(setOf(97), .6f)
        assertEquals(20, input.snapshot().assignedGamepadId)
        assertEquals(setOf(10, 20), input.snapshot().allowedGamepadIds)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
        assertEquals(0, input.snapshot().touchBits)
        assertEquals(0f, input.snapshot().axisX, 0f)
        assertFalse(input.gamepadKey(20, 96, true))
        assertTrue(input.gamepadKey(20, 97, true))
        input.configure(setOf(97), .6f, preferredGamepadId = 10)
        assertEquals(10, input.snapshot().assignedGamepadId)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
        input.removeDevice(10)
        input.gamepadMotion(20, .5f, 0f)
        assertNull(input.snapshot().assignedGamepadId)
        input.gamepadMotion(20, .7f, 0f)
        assertEquals(20, input.snapshot().assignedGamepadId)
    }

    @Test fun invalidConfigurationIsRejectedWithoutChangingHeldInput() {
        val input = router()
        input.gamepadKey(10, 96, true)
        val previous = input.snapshot()
        for (deadZone in listOf(Float.NaN, Float.POSITIVE_INFINITY, -.1f, 1.1f)) {
            assertThrows(IllegalArgumentException::class.java) { input.configure(keys, deadZone) }
        }
        assertThrows(IllegalArgumentException::class.java) { input.configure(setOf(0), .35f) }
        assertThrows(IllegalArgumentException::class.java) { input.configure(setOf(1024), .35f) }
        assertThrows(IllegalArgumentException::class.java) { input.configure((1..257).toSet(), .35f) }
        assertThrows(IllegalArgumentException::class.java) { input.configure(keys, .35f, -1) }
        assertEquals(previous, input.snapshot())
    }

    @Test fun retainedDevicesAndPressedKeysAreBoundedWithoutLosingTheAssignedPad() {
        val input = NativeInputRouter((1..256).toSet())
        input.updateGamepads(setOf(1000))
        input.gamepadKey(1000, 1, true)
        input.updateGamepads((0..2000).toSet())
        assertEquals(NativeInputRouter.MAX_GAMEPADS, input.snapshot().allowedGamepadIds.size)
        assertEquals(1000, input.snapshot().assignedGamepadId)
        for (key in 2..64) assertTrue(input.gamepadKey(1000, key, true))
        assertFalse(input.gamepadKey(1000, 65, true))
        assertEquals(64, input.snapshot().gamepadKeys.size)
        input.gamepadKey(1000, 1, false)
        assertTrue(input.gamepadKey(1000, 65, true))
        for (id in 1..8) assertTrue(input.keyboardKey(id, id, true))
        assertFalse(input.keyboardKey(9, 9, true))
        input.keyboardKey(1, 1, false)
        assertTrue(input.keyboardKey(9, 9, true))
        assertEquals(8, input.snapshot().keyboardKeys.size)
        assertFalse(input.touchButton(-1, true))
        assertFalse(input.touchButton(16, true))
        assertFalse(input.keyboardKey(-2, 10, true))
    }

    @Test fun analogueOnlyActivityClaimsOnlyAnAllowedUnassignedController() {
        val input=NativeInputRouter(keys)
        input.updateGamepads(setOf(10,20))
        assertFalse(input.claimGamepad(-1))
        assertTrue(input.claimGamepad(20))
        assertFalse(input.claimGamepad(10))
        input.gamepadMotion(10,0f,0f)
        assertEquals(20,input.snapshot().assignedGamepadId)
        input.removeDevice(20)
        assertTrue(input.claimGamepad(10))
    }

    @Test fun snapshotsAndConfigurationInputsDoNotAliasMutableState() {
        val configuredKeys = keys.toMutableSet()
        val connected = mutableSetOf(10, 20)
        val input = NativeInputRouter(configuredKeys)
        input.updateGamepads(connected)
        configuredKeys.clear()
        connected.clear()
        input.gamepadKey(10, 96, true)
        val before = input.snapshot()
        input.gamepadKey(10, 97, true)
        input.gamepadMotion(10, -1f, 0f)
        input.releaseDevice(20)
        assertEquals(setOf(96), before.pressedKeys)
        assertEquals(setOf(10, 20), before.allowedGamepadIds)
        assertEquals(0f, before.axisX, 0f)
        input.releaseDevice(10)
        assertEquals(10, input.snapshot().assignedGamepadId)
        assertTrue(input.snapshot().pressedKeys.isEmpty())
        assertEquals(0f, input.snapshot().axisX, 0f)
    }
}
