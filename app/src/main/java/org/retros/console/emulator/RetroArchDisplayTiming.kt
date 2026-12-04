package org.retros.console.emulator

import org.retros.console.display.DisplayOutput
import org.retros.console.display.preferredDisplay
import org.retros.console.display.runtimeDisplayOptions

/** A launch-time fallback for slow external output, never a physical mode change. */
object RetroArchDisplayTiming {
    const val OPTION="retroarch_low_refresh_audio"
    private const val MARKER="retros_low_refresh_timing"
    private const val PREVIOUS="retros_low_refresh_previous_vsync"
    private val key=Regex("^\\s*([A-Za-z0-9_]+)\\s*=")

    fun required(options: Map<String,String>,pkg: String,current: Int,outputs: List<DisplayOutput>): Boolean {
        if(options[OPTION]=="false")return false
        val resolved=runtimeDisplayOptions(options,pkg)
        // Runtime choice gives us no reliable destination. Never infer it from a connected TV.
        if(resolved["games_follow_display"]=="false")return false
        val target=preferredDisplay(resolved["display_output"] ?: "auto",current,outputs)
        val output=outputs.firstOrNull {it.id==target && it.id>0 && !it.simulated} ?: return false
        val hz=output.modes.firstOrNull {it.id==output.currentMode}?.hz ?: return false
        return hz.isFinite() && hz in 23f..30.5f
    }

    /** Native saves retain our unknown keys. Restore the original value or base inheritance. */
    fun merge(profile: String,enabled: Boolean): String {
        val lines=profile.lines()
        fun values(name: String)=lines.filter {key.find(it)?.groupValues?.get(1)==name}
            .map {it.substringAfter('=').trim().removeSurrounding("\"")}
        val markers=values(MARKER)
        require(markers.isEmpty() || markers==listOf("1")) {"Unexpected RetroArch timing profile."}
        val active=markers.isNotEmpty()
        if(!enabled && !active)return profile
        val previous=if(active)values(PREVIOUS).singleOrNull() else values("video_vsync").firstOrNull() ?: "inherit"
        require(previous in setOf("inherit","true","false","1","0")) {"RetroArch timing backup is incomplete."}
        val retained=lines.filterNot {key.find(it)?.groupValues?.get(1) in setOf(MARKER,PREVIOUS,"video_vsync")}
            .joinToString("\n").trimEnd('\n')
        return buildString {
            if(enabled) {
                append("$MARKER = \"1\"\n$PREVIOUS = \"$previous\"\nvideo_vsync = \"false\"\n")
            } else if(previous!="inherit")append("video_vsync = \"$previous\"\n")
            append(retained).append('\n')
        }
    }
}
