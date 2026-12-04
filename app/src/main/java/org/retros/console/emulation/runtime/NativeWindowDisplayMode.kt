package org.retros.console.emulation.runtime

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import org.json.JSONObject
import org.retros.console.display.DisplayOutput
import org.retros.console.display.DisplayRouting
import org.retros.console.display.runtimeDisplayOptions
import org.retros.console.display.selectDisplayMode

/** Only public display identities and mode preferences cross into the emulation process. */
internal class NativeDisplayPreferences private constructor(
    private val enabled: Boolean,
    modes: Map<String, String>
) {
    private val modes = modes.toMap()

    fun json(): JSONObject = JSONObject().put("schema", 1).put("enabled", enabled)
        .put("modes", JSONObject(modes))

    fun modeFor(actualDisplayId: Int?, outputs: List<DisplayOutput>): Int {
        if (!enabled || actualDisplayId == null || actualDisplayId == Display.DEFAULT_DISPLAY) return 0
        val output = outputs.firstOrNull { it.id == actualDisplayId } ?: return 0
        return selectDisplayMode(modes[output.key] ?: "auto", output.modes)
    }

    companion object {
        internal const val MAX_OUTPUTS = 64
        private const val MAX_MODE_LENGTH = 64
        private val identity = Regex("display-v1-[0-9a-f]{64}")
        private val fields = setOf("schema", "enabled", "modes")
        private val system = NativeDisplayPreferences(false, emptyMap())

        fun fromSettings(values: Map<String, String>, packageName: String, connectedKeys: List<String>): NativeDisplayPreferences {
            val enabled = runtimeDisplayOptions(values, packageName)["games_follow_display"] != "false"
            val saved = values.keys.asSequence().filter { it.startsWith("display_mode_") }
                .map { it.removePrefix("display_mode_") }.filter(identity::matches).toSet()
            // Keep connected outputs first if a device has accumulated many historical displays.
            val keys = (connectedKeys.filter { it in saved } + saved.sorted()).distinct().take(MAX_OUTPUTS)
            val modes = keys.associateWith { key ->
                values["display_mode_$key"]?.takeIf { it.length in 1..MAX_MODE_LENGTH } ?: "system"
            }
            return NativeDisplayPreferences(enabled, modes)
        }

        /** Older/malformed launch snapshots safely leave mode selection to Android. */
        fun parse(json: JSONObject?): NativeDisplayPreferences = runCatching {
            require(json != null && json.keys().asSequence().toSet() == fields)
            require(json.get("schema") == 1 && json.get("enabled") is Boolean)
            val entries = json.getJSONObject("modes")
            require(entries.length() <= MAX_OUTPUTS)
            val modes = entries.keys().asSequence().associateWith { key ->
                require(identity.matches(key))
                val value = entries.get(key)
                require(value is String && value.length in 1..MAX_MODE_LENGTH)
                value
            }
            NativeDisplayPreferences(json.getBoolean("enabled"), modes)
        }.getOrDefault(system)
    }
}

/** A standard Window request, never proof that Android changed the physical HDMI signal. */
internal class NativeWindowDisplayMode(
    private val activity: Activity,
    private val preferences: NativeDisplayPreferences,
    private val actualDisplayId: () -> Int? = { activity.window.decorView.display?.displayId },
    private val outputs: () -> List<DisplayOutput> = { DisplayRouting.outputs(activity) }
) : DisplayManager.DisplayListener {
    private val manager = activity.getSystemService(DisplayManager::class.java)
    private var resumed = false

    fun resume() {
        if (!resumed) {
            resumed = true
            manager.registerDisplayListener(this, Handler(Looper.getMainLooper()))
        }
        refresh()
    }

    fun pause() {
        if (resumed) {
            resumed = false
            manager.unregisterDisplayListener(this)
        }
    }

    fun refresh() {
        if (!resumed) return
        // The display can disappear between reading the window and enumerating its modes.
        val requested = runCatching { preferences.modeFor(actualDisplayId(), outputs()) }.getOrDefault(0)
        // Avoid a new window transaction for the display-change event our request may generate.
        if (activity.window.attributes.preferredDisplayModeId != requested) {
            activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = requested }
        }
    }

    override fun onDisplayAdded(displayId: Int) = refresh()
    override fun onDisplayChanged(displayId: Int) = refresh()
    override fun onDisplayRemoved(displayId: Int) = refresh()
}
