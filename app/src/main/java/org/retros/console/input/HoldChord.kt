package org.retros.console.input

/** Independent controller chords; unrelated gameplay buttons never delay escape. */
class HoldChord {
    private data class Press(val held: MutableSet<Int> = mutableSetOf(), val first: Long,
                             var started: Long? = null, var fired: Boolean = false)
    private val devices = mutableMapOf<Int, Press>()
    private var configured = emptySet<Int>()
    fun reset() { devices.clear() }
    fun reset(deviceId: Int) { devices.remove(deviceId) }
    private fun prepare(now: Long, combo: Set<Int>) {
        if (configured != combo) { reset(); configured = combo.toSet() }
        // A lost UP event must not leave a controller latched indefinitely.
        devices.entries.removeAll { now - (it.value.started ?: it.value.first) > 5000 }
    }
    fun key(code: Int, deviceId: Int, down: Boolean, repeat: Int, now: Long, combo: Set<Int>) {
        prepare(now, combo)
        if (code !in combo || (down && repeat != 0)) return
        val press = devices[deviceId] ?: if (down) Press(first = now).also { devices[deviceId] = it } else return
        if (down) press.held.add(code) else press.held.remove(code)
        if (press.held.isEmpty()) { devices.remove(deviceId); return }
        if (press.held == combo && !press.fired) {
            if (press.started == null) press.started = now
        } else press.started = null
    }
    /** Remaining time to the original deadline, not a fresh delay on each edge. */
    fun nextCheckDelay(now: Long, combo: Set<Int>, hold: Long): Long? {
        prepare(now, combo)
        return devices.values.filter { !it.fired && it.held == combo }
            .mapNotNull { it.started?.let { start -> (start + hold - now).coerceAtLeast(0) } }.minOrNull()
    }
    fun ready(now: Long, combo: Set<Int>, hold: Long): Boolean {
        prepare(now, combo)
        val press = devices.values.firstOrNull {
            !it.fired && it.held == combo && it.started?.let { start -> now - start >= hold } == true
        } ?: return false
        press.fired = true
        return true
    }
}
