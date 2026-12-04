package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.DisplayModeSpec
import org.retros.console.display.displayIdentity
import org.retros.console.display.runtimeDisplayOptions
import org.retros.console.display.selectDisplayMode
import org.retros.console.display.DisplayOutput
import org.retros.console.display.DisplayModeResult
import org.retros.console.display.displayModeResult
import java.util.Locale

class ExternalDisplayModelsTest {
    @Test fun interfaceScaleIsIndependentOfOutputAndRejectsInvalidValues() {
        val key=org.retros.console.display.INTERFACE_SCALE_OPTION
        fun scale(value: String)=org.retros.console.display.interfaceScale(mapOf(key to value))
        for(value in listOf("NaN","Infinity","bad",""))assertEquals(1f,scale(value),0f)
        assertEquals(.75f,scale("-1"),0f);assertEquals(2f,scale("10"),0f)
        assertEquals(.85f,scale(".85"),0f)
        assertEquals(.75f,org.retros.console.display.effectiveInterfaceScale(.75f,360,640),0f)
        assertEquals(1.5f,org.retros.console.display.interfaceScale(mapOf(key to "1.5","display_output" to "phone")),0f)
        assertEquals(1.5f,org.retros.console.display.interfaceScale(mapOf(key to "1.5","display_output" to "external:another TV")),0f)
        assertEquals(2f,org.retros.console.display.effectiveInterfaceScale(2f,1920,1080),0f)
        assertEquals(1.125f,org.retros.console.display.effectiveInterfaceScale(2f,360,800),0f)
        assertEquals(1.25f,org.retros.console.display.effectiveInterfaceScale(2f,800,400),0f)
        assertEquals(1f,org.retros.console.display.effectiveInterfaceScale(2f,0,0),0f)
    }
    private val hdmiModes=listOf(DisplayModeSpec(193,3840,2160,30.000002f),DisplayModeSpec(199,1920,1080,60.000004f))
    private val hdmi=DisplayOutput(27,"HDMI","tv",hdmiModes,193)

    @Test fun acceptedPreferenceDoesNotConfirmAnUnchangedPhysicalOutput() {
        assertEquals(DisplayModeResult.NOT_APPLIED,displayModeResult("1920x1080@60",hdmi,27))
        assertFalse(displayModeResult("1920x1080@60",hdmi,27).canKeep)
        assertFalse(displayModeResult("auto",hdmi,27).canKeep)
        assertEquals(DisplayModeResult.APPLIED,displayModeResult("1920x1080@60",hdmi.copy(currentMode=199),27))
        assertTrue(displayModeResult("auto",hdmi.copy(currentMode=199),27).canKeep)
    }

    @Test fun modeConfirmationRequiresDimensionsTimingAndCurrentDisplay() {
        val duplicates=hdmi.copy(modes=hdmiModes+hdmiModes[1].copy(id=200,hz=59.94f),currentMode=200)
        assertTrue(displayModeResult("1920x1080@60",duplicates,27).canKeep)
        assertFalse(displayModeResult("1920x1080@60",duplicates.copy(modes=duplicates.modes.map {if(it.id==200)it.copy(hz=50f) else it}),27).canKeep)
        assertEquals(DisplayModeResult.OTHER_OUTPUT,displayModeResult("1920x1080@60",duplicates,0))
        assertFalse(displayModeResult("system",duplicates,0).canKeep)
        assertEquals(DisplayModeResult.UNAVAILABLE,displayModeResult("1920x1080@60",null,27))
    }

    @Test fun unknownAndUnavailableModesCannotBeKeptAsConfirmedChanges() {
        assertEquals(DisplayModeResult.UNKNOWN,displayModeResult("1920x1080@60",hdmi.copy(currentMode=99),27))
        assertEquals(DisplayModeResult.UNAVAILABLE,displayModeResult("1920x1080@120",hdmi,27))
        assertEquals(DisplayModeResult.UNAVAILABLE,displayModeResult("garbage",hdmi,27))
        assertEquals(DisplayModeResult.SYSTEM_CHOICE,displayModeResult("system",hdmi,27))
        val wide=hdmi.copy(modes=listOf(DisplayModeSpec(3,1280,800,60f)),currentMode=3)
        assertEquals(DisplayModeResult.SYSTEM_CHOICE,displayModeResult("auto",wide,27))
    }

    @Test fun savedKeysAndLabelsAreIndependentOfIdsAndLocale() {
        val originalLocale=Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val mode=DisplayModeSpec(12,1920,1080,59.9401f)
            assertEquals("1920x1080@59.94",mode.key)
            assertEquals("1920 × 1080 · 59.94 Hz",mode.label)
            assertEquals(mode.key,mode.copy(id=97,hz=59.9399f).key)
            assertEquals("3840x2160@60",DisplayModeSpec(7,3840,2160,60f).key)
        } finally {Locale.setDefault(originalLocale)}
    }

    @Test fun persistedModeRemapsNewIdsAndSmallRefreshJitterToClosestAdvertisedRate() {
        val old=DisplayModeSpec(2,1920,1080,59.94f)
        val current=listOf(old.copy(id=41,hz=60.01f),old.copy(id=42,hz=59.95f),old.copy(id=43,hz=60.2f))
        assertEquals(42,selectDisplayMode(old.key,current.reversed()))
        assertEquals(41,selectDisplayMode(old.key,listOf(current.first())))
        assertEquals(0,selectDisplayMode(old.key,listOf(current.last())))
        assertEquals(0,selectDisplayMode(old.key,listOf(old.copy(id=9,width=1280,height=720))))
    }

    @Test fun autoPrefersSmooth60HzBeforeResolutionAndKeepsExplicitChoices() {
        val modes=listOf(
            DisplayModeSpec(1,1280,720,60f),DisplayModeSpec(2,1920,1080,60f),
            DisplayModeSpec(3,2560,1440,60f),DisplayModeSpec(4,3840,2160,30f),
            DisplayModeSpec(5,3840,2160,120f),DisplayModeSpec(6,3840,2160,59.94f),
            DisplayModeSpec(7,3840,2160,60f)
        )
        assertEquals(1,selectDisplayMode("auto",modes.take(1)))
        assertEquals(2,selectDisplayMode("auto",modes.take(2)))
        assertEquals(3,selectDisplayMode("auto",modes.take(3)))
        assertEquals(3,selectDisplayMode("auto",modes.take(4)))
        assertEquals(3,selectDisplayMode("auto",modes.take(5)))
        assertEquals(4,selectDisplayMode(modes[3].key,modes))
        assertEquals(7,selectDisplayMode("auto",modes.reversed()))
        assertEquals(6,selectDisplayMode("auto",modes.dropLast(1)))
        assertEquals(8,selectDisplayMode("auto",listOf(DisplayModeSpec(8,1366,768,60f))))
    }

    @Test fun autoFallsBackWithoutForcingUnsupported60HzOrPreferring30Over120() {
        val modes=listOf(DisplayModeSpec(1,3840,2160,30f),DisplayModeSpec(2,1920,1080,50f),DisplayModeSpec(3,2560,1440,50f))
        assertEquals(1,selectDisplayMode("auto",modes.take(1)))
        assertEquals(2,selectDisplayMode("auto",modes.take(2)))
        assertEquals(3,selectDisplayMode("auto",modes.reversed()))
        assertEquals(4,selectDisplayMode("auto",listOf(DisplayModeSpec(4,3840,2160,120f))))
        assertEquals(4,selectDisplayMode("auto",modes+DisplayModeSpec(4,3840,2160,120f)))
        assertEquals(5,selectDisplayMode("auto",listOf(DisplayModeSpec(5,3840,2160,59.94f),DisplayModeSpec(6,1920,1080,60f))))
    }

    @Test fun autoDoesNotInvent16By9For16By10OrPortraitAndSystemIsAlwaysZero() {
        val modes=listOf(DisplayModeSpec(1,1280,800,60f),DisplayModeSpec(2,1920,1200,120f),DisplayModeSpec(3,1080,1920,60f))
        assertEquals(0,selectDisplayMode("auto",modes))
        assertEquals(0,selectDisplayMode("auto",emptyList()))
        assertEquals(0,selectDisplayMode("system",listOf(DisplayModeSpec(4,3840,2160,60f))))
        assertEquals(1,selectDisplayMode(modes.first().key,modes))
    }

    @Test fun invalidOrUnavailablePreferencesCannotSelectAnArbitraryMode() {
        val valid=DisplayModeSpec(5,1920,1080,60f)
        val invalid=listOf(valid.copy(id=0),valid.copy(width=0),valid.copy(height=-1),valid.copy(hz=Float.NaN),valid.copy(hz=Float.POSITIVE_INFINITY),valid.copy(hz=0f))
        for(key in listOf("","5","1080p","1920x1080@NaN","1920x1080@Infinity","1920x1080@-60","1920x1080@0","1920x1080@60junk","1920x1080@60\n","9999999999999x1080@60","1920x1080@240")) {
            assertEquals(key,0,selectDisplayMode(key,listOf(valid)))
        }
        assertEquals(0,selectDisplayMode("auto",invalid))
        assertEquals(0,selectDisplayMode(valid.key,invalid))
        assertEquals(5,selectDisplayMode("auto",invalid+valid))
    }

    @Test fun modeIdentityIgnoresTransientIdsOrderingDuplicatesAndFloatNoise() {
        val modes=listOf(DisplayModeSpec(1,1920,1080,59.9401f),DisplayModeSpec(2,1280,720,60f))
        val first=displayIdentity(" Living Room  TV ","OEM:123",modes)
        val reconnected=listOf(modes[1].copy(id=94),modes[0].copy(id=97,hz=59.9399f),modes[1].copy(id=99))
        assertEquals(first,displayIdentity("living room TV","oem:123",reconnected))
        assertEquals(first,displayIdentity("living room TV","oem:123",reconnected.map {it.copy(hz=60.01f)}))
        assertEquals(first,displayIdentity("living room TV","oem:123",reconnected.map {it.copy(hz=60f)}))
        assertEquals(75,first.length)
        assertTrue(first.matches(Regex("display-v1-[0-9a-f]{64}")))
        assertEquals(displayIdentity("TV",null,modes),displayIdentity("TV"," ",modes))
    }

    @Test fun identitySeparatesDifferentProductsCapabilitiesAndFieldBoundaries() {
        val modes=listOf(DisplayModeSpec(1,1920,1080,60f))
        val base=displayIdentity("TV","product-a",modes)
        assertNotEquals(base,displayIdentity("TV","product-b",modes))
        assertNotEquals(base,displayIdentity("Monitor","product-a",modes))
        assertNotEquals(base,displayIdentity("TV","product-a",modes+DisplayModeSpec(2,3840,2160,60f)))
        assertNotEquals(displayIdentity("a:b","c",modes),displayIdentity("a","b:c",modes))
    }

    @Test fun runtimeProfilesApplyOnlyTheirRoutingKeysAndLeaveInputSnapshotUntouched() {
        val pkg="org.ppsspp.ppsspp"
        val original=linkedMapOf("display_output" to "external:TV","games_follow_display" to "false",
            "retroarch_core_nes" to "fceumm_libretro_android.so","provider_psp" to "ppsspp",
            "screen_brightness" to ".3","emulator_output_$pkg" to "phone","emulator_output_other.runtime" to "system")
        val snapshot=original.toMap()
        val phone=runtimeDisplayOptions(original,pkg)
        assertEquals("phone",phone["display_output"]);assertEquals("true",phone["games_follow_display"])
        assertEquals(snapshot,original)
        assertEquals(snapshot.filterKeys {it !in setOf("display_output","games_follow_display")},phone.filterKeys {it !in setOf("display_output","games_follow_display")})
        original["provider_psp"]="later-change"
        assertEquals("ppsspp",phone["provider_psp"])
        val external=runtimeDisplayOptions(snapshot+("emulator_output_$pkg" to "external"),pkg)
        assertEquals("auto",external["display_output"]);assertEquals("true",external["games_follow_display"])
        val system=runtimeDisplayOptions(snapshot+("emulator_output_$pkg" to "system"),pkg)
        assertEquals("external:TV",system["display_output"]);assertEquals("false",system["games_follow_display"])
    }

    @Test fun missingFollowInheritAndUnknownProfilesPreserveGlobalChoice() {
        val pkg="com.retroarch"
        val global=mapOf("display_output" to "external:TV","games_follow_display" to "false")
        assertEquals(global,runtimeDisplayOptions(global,pkg))
        for(profile in listOf("inherit","follow","","future-profile","external:other")) {
            val settings=global+("emulator_output_$pkg" to profile)
            assertEquals(settings,runtimeDisplayOptions(settings,pkg))
        }
        val settings=global+("emulator_output_other.package" to "phone")
        assertEquals(settings,runtimeDisplayOptions(settings,pkg))
    }
}
