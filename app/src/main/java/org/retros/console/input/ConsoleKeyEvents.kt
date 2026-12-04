package org.retros.console.input

import android.view.KeyEvent

/** Shared activity/dialog navigation contract; null consumes held confirm repeats. */
fun consoleKeyEvent(event: KeyEvent): KeyEvent? {
    val bindings=ControllerBindings.config.value
    if (event.action==KeyEvent.ACTION_DOWN && event.repeatCount>0 && event.keyCode in setOf(bindings.confirm,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER)) return null
    val mapped = when(event.keyCode) {
        bindings.confirm -> KeyEvent.KEYCODE_DPAD_CENTER
        bindings.back, KeyEvent.KEYCODE_ESCAPE -> KeyEvent.KEYCODE_BACK
        else -> return event
    }
    return KeyEvent(event.downTime,event.eventTime,event.action,mapped,event.repeatCount,event.metaState,event.deviceId,event.scanCode,event.flags,event.source)
}
