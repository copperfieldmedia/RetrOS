package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.DisplayModeSpec
import org.retros.console.display.DisplayOutput
import org.retros.console.emulator.RetroArchDisplayTiming as Timing

class RetroArchDisplayTimingTest {
    private val pkg="com.retroarch"
    private val modes=listOf(DisplayModeSpec(1,3840,2160,30f),DisplayModeSpec(2,1920,1080,60f))
    private val tv=DisplayOutput(27,"TV","tv",modes,1)
    private val base="#include \"/storage/emulated/0/Android/data/com.retroarch/files/retroarch.cfg\"\n"

    @Test fun usesObservedModeAndActualRoutingRatherThanRequestedResolution() {
        assertTrue(Timing.required(mapOf("display_mode_tv" to "1920x1080@60"),pkg,0,listOf(tv)))
        assertFalse(Timing.required(emptyMap(),pkg,27,listOf(tv.copy(currentMode=2))))
        assertFalse(Timing.required(mapOf("display_output" to "phone"),pkg,27,listOf(tv)))
        assertFalse(Timing.required(mapOf("games_follow_display" to "false"),pkg,27,listOf(tv)))
        assertFalse(Timing.required(mapOf("emulator_output_$pkg" to "phone"),pkg,27,listOf(tv)))
        assertFalse(Timing.required(mapOf("emulator_output_$pkg" to "system"),pkg,27,listOf(tv)))
        assertTrue(Timing.required(mapOf("display_output" to "phone","emulator_output_$pkg" to "external"),pkg,0,listOf(tv)))
        assertFalse(Timing.required(mapOf(Timing.OPTION to "false"),pkg,27,listOf(tv)))
    }
    @Test fun excludesMissingSimulatedInvalidAndFasterOutputs() {
        assertFalse(Timing.required(emptyMap(),pkg,27,emptyList()))
        assertFalse(Timing.required(emptyMap(),pkg,27,listOf(tv.copy(simulated=true))))
        assertFalse(Timing.required(emptyMap(),pkg,27,listOf(tv.copy(currentMode=9))))
        assertFalse(Timing.required(emptyMap(),pkg,0,listOf(tv.copy(id=0))))
        for(hz in listOf(0f,Float.NaN,Float.POSITIVE_INFINITY,22f,31f,48f,50f,59.94f,120f))
            assertFalse("Unexpected fallback at $hz",Timing.required(emptyMap(),pkg,27,listOf(tv.copy(modes=listOf(modes[0].copy(hz=hz))))))
        for(hz in listOf(23.976f,24f,25f,29.97f,30f))
            assertTrue(Timing.required(emptyMap(),pkg,27,listOf(tv.copy(modes=listOf(modes[0].copy(hz=hz))))))
    }
    @Test fun selectsCurrentOrExplicitDisplayWithoutTakingAnotherDisplaysRate() {
        val fast=tv.copy(id=28,key="fast",currentMode=2)
        assertFalse(Timing.required(emptyMap(),pkg,28,listOf(tv,fast)))
        assertTrue(Timing.required(mapOf("display_output" to "external-key:tv"),pkg,28,listOf(tv,fast)))
        assertTrue(Timing.required(mapOf("display_output" to "external-key:gone"),pkg,27,listOf(tv)))
    }
    @Test fun restoresEveryPriorVsyncChoiceAndPreservesNativeSettings() {
        for(value in listOf("true","false","1","0")) {
            val original="video_vsync = \"$value\"\naudio_sync = \"true\"\nvideo_threaded = \"false\"\ninput_player1_a_btn = \"97\"\n"+base
            val managed=Timing.merge(original,true)
            assertEquals(managed,Timing.merge(managed,true))
            assertTrue(managed.contains("video_vsync = \"false\""))
            val saved=managed.replace("input_player1_a_btn = \"97\"","input_player1_a_btn = \"99\"")
            val restored=Timing.merge(saved,false)
            assertEquals(original.replace("input_player1_a_btn = \"97\"","input_player1_a_btn = \"99\""),restored)
            assertEquals(restored,Timing.merge(restored,false))
        }
    }
    @Test fun nativeSaveAndRepeatedSlowFastTransitionsDoNotTurnTemporaryVsyncIntoPermanentValue() {
        var profile=base
        repeat(3) {
            val enabled=Timing.merge(profile,true)
            // Native rewrites known settings while retaining unknown ownership metadata.
            val saved=enabled.lines().reversed().joinToString("\n").replace("video_vsync = \"false\"","video_vsync = \"false\"\naudio_latency = \"128\"")
            profile=Timing.merge(saved,false)
            assertFalse(profile.contains("video_vsync"));assertFalse(profile.contains("retros_low_refresh"))
            assertTrue(profile.contains(base.trim()));assertTrue(profile.contains("audio_latency = \"128\""))
        }
    }
    @Test fun corruptOwnershipOrBackupFailsWithoutGuessingASetting() {
        val enabled=Timing.merge(base,true)
        for(bad in listOf(enabled.replace("retros_low_refresh_timing = \"1\"","retros_low_refresh_timing = \"2\""),
            enabled+"retros_low_refresh_timing = \"1\"\n",enabled.replace("retros_low_refresh_previous_vsync = \"inherit\"\n",""),
            enabled.replace("previous_vsync = \"inherit\"","previous_vsync = \"bad\""))) {
            assertThrows(IllegalArgumentException::class.java){Timing.merge(bad,false)}
            assertThrows(IllegalArgumentException::class.java){Timing.merge(bad,true)}
        }
    }
}
