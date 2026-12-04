package org.retros.console.emulation.runtime

import kotlin.math.abs

/**
 * Single-player input state owned by the activity/UI thread. Android device discovery stays
 * outside this class: [updateGamepads] must receive PhysicalControllers.snapshot(...).keys.
 * Route gamepad events here even when rejected; never retry a rejected pad as a keyboard.
 * HostSettings maps [Snapshot.pressedKeys] and applies its deadzone to the returned axes;
 * [Snapshot.touchBits] already contains Libretro button bits and is added afterwards.
 */
class NativeInputRouter(
    acceptedKeys: Set<Int>,
    deadZone: Float = .35f,
    preferredGamepadId: Int? = null
) {
    data class Snapshot(
        val assignedGamepadId: Int?,
        val allowedGamepadIds: Set<Int>,
        val gamepadKeys: Set<Int>,
        val keyboardKeys: Set<Int>,
        val axisX: Float,
        val axisY: Float,
        val touchBits: Int
    ) {
        val pressedKeys: Set<Int> get() = gamepadKeys + keyboardKeys
    }

    private data class PadState(
        val keys: MutableSet<Int> = linkedSetOf(),
        var x: Float = 0f,
        var y: Float = 0f,
        var hatX: Float = 0f,
        var hatY: Float = 0f
    ) {
        fun horizontal(deadZone: Float) = hatX.takeIf { abs(it) > deadZone } ?: x
        fun vertical(deadZone: Float) = hatY.takeIf { abs(it) > deadZone } ?: y
    }

    private var accepted = checkedKeys(acceptedKeys)
    private var selectionDeadZone = checkedDeadZone(deadZone)
    private var preferredId = checkedPreference(preferredGamepadId)
    private var assignedId: Int? = null
    private var allowed = emptySet<Int>()
    private val pads = mutableMapOf<Int, PadState>()
    private val keyboards = mutableMapOf<Int, MutableSet<Int>>()
    private var touch = 0

    /**
     * Remapping clears held input so an old key cannot remain latched under a new mapping.
     * Ordinary configuration changes preserve assignment. An explicitly changed preference
     * selects that controller when already connected; otherwise it applies on next assignment.
     * Invalid configuration leaves all existing state intact.
     */
    fun configure(
        acceptedKeys: Set<Int>,
        deadZone: Float,
        preferredGamepadId: Int? = preferredId
    ) {
        val nextKeys = checkedKeys(acceptedKeys)
        val nextDeadZone = checkedDeadZone(deadZone)
        val nextPreference = checkedPreference(preferredGamepadId)
        val preferenceChanged = nextPreference != preferredId
        accepted = nextKeys
        selectionDeadZone = nextDeadZone
        preferredId = nextPreference
        releaseAll()
        if (preferenceChanged && nextPreference != null && nextPreference in allowed) {
            assignedId = nextPreference
        }
        selectPreferredIfUnassigned()
    }

    /** Neutral discovery never assigns a pad except an explicit connected preference. */
    fun updateGamepads(allowedPhysicalIds: Set<Int>) {
        // Bound retained device state deterministically, retaining the active/preferred pad
        // before lower device IDs when an unusually large discovery snapshot is supplied.
        val next = linkedSetOf<Int>()
        assignedId?.takeIf { it in allowedPhysicalIds }?.let(next::add)
        preferredId?.takeIf { it in allowedPhysicalIds }?.let(next::add)
        for (id in allowedPhysicalIds.asSequence().filter { it >= 0 }.sorted()) {
            if (next.size == MAX_GAMEPADS) break
            next.add(id)
        }
        allowed = next.toSet()
        pads.keys.retainAll(allowed)
        if (assignedId !in allowed) assignedId = null
        selectPreferredIfUnassigned()
    }

    /** Returns whether this is an accepted gamepad key event, including secondary pads. */
    fun gamepadKey(deviceId: Int, keyCode: Int, pressed: Boolean): Boolean {
        if (deviceId !in allowed || keyCode !in accepted) return false
        if (!pressed) {
            pads[deviceId]?.keys?.remove(keyCode)
            return true // A key-up can never select player one.
        }
        val state = pads.getOrPut(deviceId) { PadState() }
        if (!press(state.keys, keyCode)) return false
        if (assignedId == null) assignedId = deviceId
        return true
    }

    /** Stick and hat values stay per device; a secondary neutral event cannot release pad one. */
    fun gamepadMotion(deviceId: Int, x: Float, y: Float, hatX: Float = 0f, hatY: Float = 0f): Boolean {
        if (deviceId !in allowed) return false
        val state = pads.getOrPut(deviceId) { PadState() }
        state.x = axis(x)
        state.y = axis(y)
        state.hatX = axis(hatX)
        state.hatY = axis(hatY)
        if (assignedId == null &&
            (abs(state.horizontal(selectionDeadZone)) > selectionDeadZone ||
                abs(state.vertical(selectionDeadZone)) > selectionDeadZone)
        ) assignedId = deviceId
        return true
    }

    /** Analogue-only activity can claim player one without becoming a digital D-pad. */
    fun claimGamepad(deviceId: Int): Boolean {
        if(deviceId !in allowed)return false
        if(assignedId==null)assignedId=deviceId
        return assignedId==deviceId
    }

    /** Genuine keyboard events only; keyboard state neither selects nor replaces a gamepad. */
    fun keyboardKey(deviceId: Int, keyCode: Int, pressed: Boolean): Boolean {
        if (deviceId < -1 || keyCode !in accepted) return false
        if (!pressed) {
            keyboards[deviceId]?.let { keys ->
                keys.remove(keyCode)
                if (keys.isEmpty()) keyboards.remove(deviceId)
            }
            return true
        }
        if (deviceId !in keyboards && keyboards.size >= MAX_KEYBOARDS) return false
        return press(keyboards.getOrPut(deviceId) { linkedSetOf() }, keyCode)
    }

    /** Touch controls use Libretro button IDs 0..15, independently of Android key remapping. */
    fun touchButton(libretroBit: Int, pressed: Boolean): Boolean {
        if (libretroBit !in 0..15) return false
        val mask = 1 shl libretroBit
        touch = if (pressed) touch or mask else touch and mask.inv()
        return true
    }

    /** Device capability changes can release that device without handing player one away. */
    fun releaseDevice(deviceId: Int) {
        pads.remove(deviceId)
        keyboards.remove(deviceId)
    }

    /** Removal forgets both presence and held state. The next meaningful pad input can claim. */
    fun removeDevice(deviceId: Int) {
        releaseDevice(deviceId)
        allowed = allowed - deviceId
        if (assignedId == deviceId) assignedId = null
        selectPreferredIfUnassigned()
    }

    /** Pause, menu and focus loss release everything while retaining connected assignment. */
    fun releaseAll() {
        pads.clear()
        keyboards.clear()
        touch = 0
    }

    fun snapshot(): Snapshot {
        val pad = assignedId?.let(pads::get)
        return Snapshot(
            assignedId,
            allowed.toSet(),
            pad?.keys?.toSet().orEmpty(),
            keyboards.values.flatMap { it }.toSet(),
            pad?.horizontal(selectionDeadZone) ?: 0f,
            pad?.vertical(selectionDeadZone) ?: 0f,
            touch
        )
    }

    private fun selectPreferredIfUnassigned() {
        if (assignedId == null && preferredId in allowed) assignedId = preferredId
    }

    private fun press(keys: MutableSet<Int>, keyCode: Int): Boolean {
        if (keyCode !in keys && keys.size >= MAX_PRESSED_KEYS_PER_DEVICE) return false
        keys.add(keyCode)
        return true
    }

    private fun axis(value: Float) = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f

    companion object {
        const val MAX_GAMEPADS = 32
        const val MAX_KEYBOARDS = 8
        const val MAX_ACCEPTED_KEYS = 256
        const val MAX_PRESSED_KEYS_PER_DEVICE = 64
        const val MAX_KEY_CODE = 1023

        private fun checkedKeys(keys: Set<Int>): Set<Int> {
            require(keys.size <= MAX_ACCEPTED_KEYS && keys.all { it in 1..MAX_KEY_CODE }) {
                "Input key mapping exceeds supported bounds."
            }
            return keys.toSet()
        }

        private fun checkedDeadZone(deadZone: Float): Float {
            require(deadZone.isFinite() && deadZone in 0f..1f) { "Invalid controller deadzone." }
            return deadZone
        }

        private fun checkedPreference(deviceId: Int?): Int? {
            require(deviceId == null || deviceId >= 0) { "Invalid preferred gamepad." }
            return deviceId
        }
    }
}
