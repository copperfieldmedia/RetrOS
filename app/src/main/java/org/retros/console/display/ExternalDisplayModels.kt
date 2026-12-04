package org.retros.console.display

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

/** An advertised physical mode; its transient Android ID is never part of the saved key. */
data class DisplayModeSpec(val id: Int,val width: Int,val height: Int,val hz: Float) {
    val key: String get()=if(valid) "${width}x${height}@${roundedHz(hz)}" else "invalid"
    val label: String get()=if(valid) "$width × $height · ${roundedHz(hz)} Hz" else "Unavailable mode"
    internal val valid: Boolean get()=id>0 && width>0 && height>0 && hz.isFinite() && hz>=1f
}

private fun roundedHz(hz: Float): String=BigDecimal.valueOf(hz.toDouble())
    .setScale(2,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/**
 * Best-effort public identity, not a hardware serial number. Identical products can share it.
 * IDs, enumeration order, duplicate modes and harmless whitespace do not affect the result.
 * Identity capabilities round refresh to whole Hz, grouping common 59.94/60 Hz reporting jitter;
 * exact selection keys retain their finer precision. This is a best-effort product fingerprint.
 */
fun displayIdentity(name: String,productIdentity: String?,modes: List<DisplayModeSpec>): String {
    fun normalized(value: String)=value.trim().replace(Regex("\\s+")," ").lowercase(Locale.ROOT)
    val parts=listOf(normalized(name),normalized(productIdentity.orEmpty()))+
        modes.filter {it.valid}.map {
            "${it.width}x${it.height}@"+BigDecimal.valueOf(it.hz.toDouble()).setScale(0,RoundingMode.HALF_UP).toPlainString()
        }.distinct().sorted()
    // Length framing prevents delimiter characters in a display name from aliasing other fields.
    val canonical=buildString {
        append("retros-display-v1;")
        parts.forEach {append(it.length);append(':');append(it);append(';')}
    }
    val digest=MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
    return "display-v1-"+digest.joinToString("") {"%02x".format(Locale.ROOT,it.toInt() and 0xff)}
}

private val modeKeyPattern=Regex("^([1-9][0-9]*)x([1-9][0-9]*)@([0-9]+(?:\\.[0-9]+)?)$")

enum class DisplayModeResult { APPLIED, NOT_APPLIED, UNKNOWN, UNAVAILABLE, OTHER_OUTPUT, SYSTEM_CHOICE;
    val canKeep: Boolean get()=this==APPLIED || this==SYSTEM_CHOICE
}

/** A stored/window preference is not confirmation that Android changed the physical mode. */
fun displayModeResult(preference: String,output: DisplayOutput?,currentDisplayId: Int): DisplayModeResult {
    if(output==null)return DisplayModeResult.UNAVAILABLE
    if(output.id!=currentDisplayId)return DisplayModeResult.OTHER_OUTPUT
    val target=selectDisplayMode(preference,output.modes)
    if(target==0)return if(preference in setOf("system","auto"))DisplayModeResult.SYSTEM_CHOICE else DisplayModeResult.UNAVAILABLE
    val requested=output.modes.firstOrNull {it.id==target && it.valid} ?: return DisplayModeResult.UNAVAILABLE
    val actual=output.modes.firstOrNull {it.id==output.currentMode && it.valid} ?: return DisplayModeResult.UNKNOWN
    // Some displays advertise duplicate IDs for the same dimensions/timing.
    return if(actual.width==requested.width && actual.height==requested.height && abs(actual.hz-requested.hz)<=.1f)
        DisplayModeResult.APPLIED else DisplayModeResult.NOT_APPLIED
}

/**
 * Returns a current advertised ID or 0 (Android/system choice). Auto prefers 16:9 modes
 * near 60 Hz before resolution: a 4K30 sink must not displace an available 1080p60 mode.
 * When no near-60 mode is offered, retain resolution preference among modes at least
 * 59 Hz; only fall back to slower output when necessary. Explicit
 * user choices remain exact. It does not invent a 16:9 mode for a 16:10 sink.
 */
fun selectDisplayMode(preference: String,modes: List<DisplayModeSpec>): Int {
    if(preference=="system")return 0
    val valid=modes.filter {it.valid}
    if(preference=="auto") {
        val widescreen=valid.filter {
            // Include the standard rounded-pixel 1366×768 mode without admitting 16:10.
            abs(it.width.toDouble()/it.height-16.0/9.0)<=0.002
        }
        val near60=widescreen.filter {abs(it.hz.toDouble()-60.0)<=0.5}
        val candidates=near60.ifEmpty {widescreen.filter {it.hz>=59f}}.ifEmpty {
            val fastest=widescreen.maxOfOrNull {it.hz}
            widescreen.filter {it.hz==fastest}
        }
        return candidates.sortedWith(compareByDescending<DisplayModeSpec> {it.width.toLong()*it.height}
            .thenBy {abs(it.hz.toDouble()-60.0)}.thenByDescending {it.hz}.thenBy {it.id})
            .firstOrNull()?.id ?: 0
    }
    val match=modeKeyPattern.matchEntire(preference) ?: return 0
    val width=match.groupValues[1].toIntOrNull() ?: return 0
    val height=match.groupValues[2].toIntOrNull() ?: return 0
    val hz=match.groupValues[3].toDoubleOrNull()?.takeIf {it.isFinite() && it>=1.0} ?: return 0
    return valid.filter {it.width==width && it.height==height && abs(it.hz.toDouble()-hz)<=0.10001}
        .minWithOrNull(compareBy<DisplayModeSpec> {abs(it.hz.toDouble()-hz)}.thenBy {it.id})?.id ?: 0
}

/** Launch-routing preferences only. No native runtime or per-game configuration is rewritten. */
fun runtimeDisplayOptions(settings: Map<String,String>,packageName: String): Map<String,String> {
    val result=settings.toMutableMap()
    when(settings["emulator_output_$packageName"]) {
        "system" -> result["games_follow_display"]="false"
        "phone" -> {result["display_output"]="phone";result["games_follow_display"]="true"}
        "external" -> {result["display_output"]="auto";result["games_follow_display"]="true"}
        // Missing, inherit, follow and unknown future values preserve the global preference.
    }
    return result.toMap()
}
