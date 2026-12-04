package org.retros.console.display

const val INTERFACE_SCALE_OPTION="interface_scale"
val interfaceScaleRange = .75f..2f

/** App-local layout density. Does not change Android density, HDMI modes or emulator rendering. */
fun interfaceScale(options: Map<String,String>): Float =
    options[INTERFACE_SCALE_OPTION]?.toFloatOrNull()?.takeIf {it.isFinite()}?.coerceIn(interfaceScaleRange) ?: 1f

/** Retain a usable viewport on small handsets, split windows and low-resolution outputs. */
fun effectiveInterfaceScale(requested: Float,widthDp: Int,heightDp: Int): Float {
    val safe=requested.takeIf {it.isFinite()}?.coerceIn(interfaceScaleRange) ?: 1f
    val limit=minOf(widthDp/320f,heightDp/320f).coerceAtLeast(1f)
    return minOf(safe,limit)
}
