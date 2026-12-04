package org.retros.console.device
import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.*
import android.view.InputDevice
import org.retros.console.model.Capability
import org.json.JSONArray
import org.json.JSONObject
class DeviceCapabilities(private val context: Context) {
    fun read(profile: String="Live device"): List<Capability> {
        if(profile != "Live device") return listOf(Capability("Profile",profile,"simulated"),Capability("Memory",when(profile) { "Low-end" -> "2 GB"; "Mid-range" -> "4 GB"; else -> "8 GB" },"simulated"),Capability("External display",if(profile == "Missing display") "not present" else "unknown","simulated"),Capability("Physical capability", "Simulation does not verify real hardware", "unknown"))
        val mem=ActivityManager.MemoryInfo(); (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
        val displays=(context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).displays
        val power=context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return listOf(
            Capability("Device","${Build.MANUFACTURER} ${Build.MODEL}"),Capability("Android","${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}"),
            Capability("CPU ABI",Build.SUPPORTED_ABIS.joinToString()),Capability("Memory","${mem.totalMem/(1024*1024)} MB total · ${mem.availMem/(1024*1024)} MB available"),
            Capability("App storage","${context.filesDir.usableSpace/(1024*1024)} MB available"),
            Capability("Displays",displays.joinToString { "${it.mode.physicalWidth}×${it.mode.physicalHeight} @ ${it.mode.refreshRate.toInt()} Hz" }),
            Capability("External display connected",if(displays.size>1) "Yes" else "Not detected"),
            Capability("Controllers",InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD }.joinToString { it.name }.ifBlank { "None detected · keyboard and touch available" }),
            Capability("Power saver",if(power.isPowerSaveMode) "On" else "Off"),
            Capability("Thermal status",if(Build.VERSION.SDK_INT>=29) power.currentThermalStatus.toString() else "Unavailable",if(Build.VERSION.SDK_INT>=29) "detected" else "unknown"),
            Capability("GPU renderer","Not queried","unknown"),Capability("USB video / DP Alt Mode","Requires device-specific testing","unknown"),Capability("Headless boot / charging pass-through","Requires physical validation","unknown")
        )
    }
    fun candidates(): String=runCatching {val data=JSONObject(context.assets.open("device-compatibility.json").bufferedReader().use {it.readText()}).getJSONArray("devices");(0 until data.length()).joinToString("\n") {data.getJSONObject(it).getString("name")+" · unverified candidate"}}.getOrDefault("Compatibility database unavailable")
    fun lastCrash()=CrashJournal.read(context)
    fun clearCrash()=CrashJournal.clear(context)
    fun export()=JSONObject().put("schemaVersion",1).put("application","Android RetrOS ${org.retros.console.BuildConfig.VERSION_NAME}").put("lastCrash",lastCrash() ?: JSONObject.NULL).put("capabilities",JSONArray().apply { read().forEach { put(JSONObject().put("name",it.name).put("value",it.value).put("provenance",it.provenance)) } }).toString(2)
}
