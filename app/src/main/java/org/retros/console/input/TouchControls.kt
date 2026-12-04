package org.retros.console.input

import android.view.InputDevice

/** Detection is for the frontend's status. External runtimes own their overlays
 * and handle hotplug themselves; no fabricated launch extras or private writes. */
object PhysicalControllers {
    data class Device(val id: Int,val name: String,val sources: Int,val virtual: Boolean)
    fun snapshot(devices: Iterable<Device>)=devices.filter {isGamepad(it.sources,it.virtual)}.associate {it.id to it.name}
    fun isGamepad(sources: Int,virtual: Boolean)=!virtual &&
        (sources and InputDevice.SOURCE_GAMEPAD==InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK==InputDevice.SOURCE_JOYSTICK)
}

enum class TouchHideMode(val label: String) {
    CONNECTION("Hide when connected"),
    IDLE("Hide after inactivity"), MANUAL("Manual overlay toggle")
}
data class TouchControlGuide(val mode: TouchHideMode,val steps: String,val recovery: String)
object TouchControls {
    fun guide(providerId: String): TouchControlGuide?=when {
        providerId.startsWith("retroarch") -> TouchControlGuide(TouchHideMode.CONNECTION,
            "Settings → On-Screen Display → On-Screen Overlay → Hide Overlay When Controller Is Connected. Turn it on, then use Main Menu → Configuration File → Save Current Configuration.",
            "Keep Display Overlay enabled. This version can retain a disconnected controller and leave the overlay hidden. Use Android Back or F1 for its menu, then Quit and relaunch without the controller. Game/core overrides can take precedence.")
        providerId=="nethersx2" -> TouchControlGuide(TouchHideMode.CONNECTION,
            "Controller Settings → Touchscreen → Hide With External Controller. Turn it on to hide touch controls when a physical controller is detected.",
            "Keep a touchscreen controller layout selected so it remains available without a controller. Per-game controller settings can override the global option.")
        providerId.startsWith("ppsspp") -> TouchControlGuide(TouchHideMode.IDLE,
            "Settings → Controls → On-screen touch controls → Auto-hide buttons after delay. Choose a short delay, such as 3 seconds.",
            "Keep On-screen touch controls enabled. Touching the screen brings them back. This uses touch inactivity, not controller connection; game-specific settings can override it.")
        providerId=="dolphin" -> TouchControlGuide(TouchHideMode.MANUAL,
            "While a game is running, open Back → Overlay Controls → Toggle Controls → Toggle All.",
            "Dolphin 2609b has no controller-connected auto-hide switch. Use the same menu to restore buttons. Keep Back / the emulator menu accessible on your controller.")
        else -> null
    }
}
