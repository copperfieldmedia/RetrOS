package org.retros.console.frontend

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The disc stores hue and saturation in Cartesian coordinates. The outer arc sets HSV value. */
internal data class WheelColour(val point: Offset, val brightness: Float) {
    val saturation get() = point.getDistance().coerceAtMost(1f)
    val hue get() = angle(point)
    fun colour(value: Float = brightness) = Color.hsv(hue, saturation, value)
    fun hex() = "#" + (colour().toArgb() and 0xffffff).toString(16).padStart(6, '0').uppercase()
    fun position(next: Offset): WheelColour = copy(point = next / max(1f, next.getDistance()))
    fun shade(value: Float) = copy(brightness = value.coerceIn(0f, 1f))
    fun description() = "Hue ${hue.roundToInt() % 360}°, saturation ${(saturation * 100).roundToInt()}%, brightness ${(brightness * 100).roundToInt()}%"

    companion object {
        const val ARC_START = 135f
        const val ARC_SWEEP = 270f

        fun fromHex(hex: String): WheelColour {
            val rgb = hex.removePrefix("#").toInt(16)
            val r = (rgb shr 16 and 255) / 255f
            val g = (rgb shr 8 and 255) / 255f
            val b = (rgb and 255) / 255f
            val value = max(r, max(g, b))
            val delta = value - min(r, min(g, b))
            if (delta == 0f) return WheelColour(Offset.Zero, value)
            val sector = when (value) {
                r -> (g - b) / delta
                g -> (b - r) / delta + 2
                else -> (r - g) / delta + 4
            }
            return WheelColour(unitAt(sector * 60f) * (delta / value), value)
        }

        fun unitAt(degrees: Float): Offset {
            val radians = degrees * PI / 180
            return Offset(cos(radians).toFloat(), sin(radians).toFloat())
        }

        private fun angle(vector: Offset): Float {
            val degrees = (atan2(vector.y.toDouble(), vector.x.toDouble()) * 180 / PI + 360) % 360
            return degrees.toFloat().let { if (it >= 360f) 0f else it }
        }

        fun arcValue(vector: Offset): Float {
            val sweep = (angle(vector) - ARC_START + 360) % 360
            return when {
                sweep <= ARC_SWEEP -> sweep / ARC_SWEEP
                sweep < (360f + ARC_SWEEP) / 2f -> 1f
                else -> 0f
            }
        }
    }
}
