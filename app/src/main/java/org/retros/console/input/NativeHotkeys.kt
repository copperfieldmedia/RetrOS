package org.retros.console.input

object NativeHotkeys {
    const val STYLUS = "n3ds_stylus_hotkey"
    val defaults = mapOf("capture_screenshot" to "109,103", "capture_video" to "109,105", STYLUS to "109,107")
    fun buttons(encoded: String): Set<Int> = encoded.split(',').mapNotNull(String::toIntOrNull).toSet()
        .takeIf { it.size == 2 && ControllerBindings.buttons.containsAll(it) }.orEmpty()
}
