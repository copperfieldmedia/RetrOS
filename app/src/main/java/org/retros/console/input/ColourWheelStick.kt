package org.retros.console.input

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

/** One per frontend window, so a wheel on HDMI never captures input on the phone. */
internal class ColourWheelStick(private val context: Context) {
    private var target: ((Offset) -> Unit)? = null
    private var lastDevice = -1
    private var profileDevice = -1
    private var mapper: NativePadMapper? = null
    private var tilted = false
    private var entering = false
    private val hatNavigation = AxisNavigator()
    private var hatDevice: Int? = null

    fun bind(listener: (Offset) -> Unit) {
        target?.invoke(Offset.Zero)
        target = listener
        entering = tilted
    }

    fun unbind(listener: (Offset) -> Unit) {
        if (target === listener) {
            listener(Offset.Zero)
            target = null
        }
    }

    fun reset(device: Int? = null) {
        if (device != null && device != lastDevice) return
        tilted = false
        entering = false
        hatNavigation.reset()
        hatDevice = null
        profileDevice = -1
        mapper = null
        target?.invoke(Offset.Zero)
    }

    fun motion(event: MotionEvent, direction: (Int) -> Unit): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action != MotionEvent.ACTION_MOVE) return false
        lastDevice = event.deviceId
        val listener = target
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val hasHat = abs(hatX) > .2f || abs(hatY) > .2f
        // Some pads send their D-pad as axes. Handle one press here, including its
        // release after focus moves, so Android cannot also navigate the next field.
        if ((listener != null && hasHat) || hatDevice == lastDevice) {
            listener?.invoke(Offset.Zero)
            if (hasHat) {
                hatDevice = lastDevice
                if (listener != null) hatNavigation.update(hatX, hatY, event.eventTime)?.let(direction)
            } else {
                hatNavigation.reset()
                hatDevice = null
            }
            return true
        }
        if (listener != null && profileDevice != lastDevice) {
            profileDevice = lastDevice
            mapper = event.device?.let { NativeControllerProfiles.load(context, it) }
                ?.takeIf { p -> p.bindings.keys.any { it in listOf("lx+", "lx-", "ly+", "ly-") } }
                ?.let(::NativePadMapper)
        }
        val pad = if (listener != null) mapper else null
        pad?.motion(event)
        val raw = Offset(pad?.axis("lx", MotionEvent.AXIS_X) ?: event.getAxisValue(MotionEvent.AXIS_X),
            pad?.axis("ly", MotionEvent.AXIS_Y) ?: event.getAxisValue(MotionEvent.AXIS_Y))
        val drive = velocity(raw)
        val wasTilted = tilted
        tilted = drive != Offset.Zero
        if (listener == null) return false
        if (entering) {
            entering = tilted
            return tilted
        }
        listener(drive)
        return tilted || wasTilted
    }

    companion object {
        /** Disc radii per second. A radial dead zone removes drift without favouring diagonals. */
        fun velocity(raw: Offset): Offset {
            val magnitude = raw.getDistance()
            if (!magnitude.isFinite() || magnitude <= .20f) return Offset.Zero
            val strength = ((magnitude.coerceAtMost(1f) - .20f) / .80f)
            return (raw / magnitude) * (1.45f * strength * strength)
        }
    }
}
