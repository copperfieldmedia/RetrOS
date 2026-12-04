package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.emulator.RetroArchControllers.Companion as Profiles
import org.retros.console.emulator.RetroArchControllers.Companion.Pad

class RetroArchControllersTest {
    private val base="/storage/emulated/0/Android/data/com.retroarch/files/retroarch.cfg"
    private val xbox=Pad(30,1,0x45e,0x2e0,"Xbox Wireless Controller")
    @Test fun nativeExitRestoresOriginalPrivateSettingsAndNeverLeaksToServiceMode() {
        val original=Profiles.merge(null,base,xbox,emptyMap())+"input_quit_gamepad_combo = \"2\"\nquit_press_twice = \"true\"\nvideo_smooth = \"false\"\n"
        val native=Profiles.merge(original,base,xbox,emptyMap(),nativeExit=true)
        assertTrue(native.contains("input_quit_gamepad_combo = \"8\""))
        assertTrue(native.contains("quit_press_twice = \"false\""))
        assertTrue(native.contains("input_menu_toggle_gamepad_combo = \"4\""))
        assertEquals(native,Profiles.merge(native,base,xbox,emptyMap(),nativeExit=true))
        val restored=Profiles.merge(native,base,xbox,emptyMap())
        assertTrue(restored.contains("input_quit_gamepad_combo = \"2\""))
        assertTrue(restored.contains("quit_press_twice = \"true\""))
        assertTrue(restored.contains("video_smooth = \"false\""))
        assertFalse(restored.contains("retros_native_exit_"))
        assertEquals(restored,Profiles.merge(restored,base,xbox,emptyMap()))
        val inherited=Profiles.merge(null,base,xbox,emptyMap(),nativeExit=true)
        val reverted=Profiles.merge(inherited,base,xbox,emptyMap())
        assertFalse(reverted.contains("input_quit_gamepad_combo"));assertFalse(reverted.contains("quit_press_twice"))
        assertTrue(reverted.contains("#include \"$base\""))
        for(value in listOf("0","1")) {
            val saved=Profiles.merge(null,base,xbox,emptyMap())+"quit_press_twice = \"$value\"\n"
            assertTrue(Profiles.merge(Profiles.merge(saved,base,xbox,emptyMap(),nativeExit=true),base,xbox,emptyMap()).contains("quit_press_twice = \"$value\""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Profiles.merge(native.lines().filterNot {it.startsWith("retros_native_exit_previous_quit_press_twice")}.joinToString("\n"),base,xbox,emptyMap())
        }
    }
    @Test fun hardwareIdentityDoesNotDependOnAndroidOrRetroArchPortIndex() {
        assertEquals("045e:02e0 Xbox Wireless Controller",Profiles.reservation(xbox))
        assertEquals(Profiles.reservation(xbox).take(9),Profiles.reservation(xbox.copy(id=62,number=2,name="Different display name")).take(9))
        assertEquals("045e:02e0 Controller",Profiles.reservation(xbox.copy(name="\"\\\n")))
        assertEquals(70,Profiles.reservation(xbox.copy(name="A".repeat(1000))).length)
        assertEquals(250,Profiles.reservation(xbox.copy(name="🎮".repeat(200))).toByteArray(Charsets.UTF_8).size)
        assertTrue(Profiles.reservation(xbox.copy(name="🎮".repeat(200))).endsWith("🎮"))
        assertThrows(IllegalArgumentException::class.java){Profiles.reservation(xbox.copy(vendor=0,product=0,name="遊".repeat(100)))}
        assertEquals("Generic pad",Profiles.reservation(xbox.copy(vendor=0,product=0,name="Generic pad")))
        for(name in listOf("bad\nname","bad\"name","bad\\name","","045e:02e0 Custom")) {
            assertThrows(IllegalArgumentException::class.java){Profiles.reservation(xbox.copy(vendor=0,product=0,name=name))}
        }
        assertThrows(IllegalArgumentException::class.java){Profiles.reservation(xbox.copy(vendor=65536))}
    }
    @Test fun onlyReviewedReleaseAndBuildSuffixesEnableTheNativeContract() {
        listOf("1.22.2","1.22.2_GIT","1.22.2-dev").forEach {assertTrue(Profiles.supportedVersion(it))}
        listOf("1.22.20","1.22.3","1.22.2garbage","").forEach {assertFalse(Profiles.supportedVersion(it))}
    }
    @Test fun playerSelectionIsDeterministicWithoutMixingIdenticalDevices() {
        assertNull(Profiles.choose(emptyList()))
        assertEquals(xbox,Profiles.choose(listOf(xbox.copy(id=31,number=2),xbox)))
        assertEquals(xbox,Profiles.choose(listOf(xbox.copy(id=31,number=0),xbox)))
    }
    @Test fun managedKeysPrecedeTheBaseAndNativeSavedChangesSurviveNextLaunch() {
        val initial=Profiles.merge(null,base,xbox,emptyMap())
        assertTrue(initial.indexOf("input_menu_toggle_gamepad_combo")<initial.indexOf("#include"))
        val saved=initial.replace("#include", "video_smooth = \"false\"\ncustom_unknown_key = \"keep me\"\n#include")+
            "input_player1_reserved_device = \"duplicate\"\n"
        val updated=Profiles.merge(saved,base,xbox.copy(vendor=0x54c,product=0x9cc),emptyMap())
        assertTrue(updated.contains("video_smooth = \"false\""));assertTrue(updated.contains("custom_unknown_key = \"keep me\""))
        assertTrue(updated.contains("input_player1_reserved_device = \"054c:09cc Xbox Wireless Controller\""))
        assertEquals(1,updated.lineSequence().count {it.startsWith("input_player1_reserved_device")})
        assertEquals(1,updated.lineSequence().count {it.startsWith("#include")})
        assertTrue(updated.contains("input_player1_joypad_index = \"0\""))
        assertEquals(updated,Profiles.merge(updated,base,xbox.copy(vendor=0x54c,product=0x9cc),emptyMap()))
    }
    @Test fun noControllerRetainsLastPreferenceAndSwitchesReturnSpecificKeysToTheBase() {
        val initial=Profiles.merge(null,base,xbox,emptyMap())
        assertEquals(initial,Profiles.merge(initial,base,null,emptyMap()))
        val manual=Profiles.merge(initial,base,xbox,mapOf("retroarch_player1_auto" to "false","retroarch_menu_auto" to "false","retroarch_touch_auto" to "false"))
        assertFalse(manual.contains("input_player1_"));assertFalse(manual.contains("input_menu_toggle"));assertFalse(manual.contains("input_overlay"))
        assertTrue(manual.contains("#include \"$base\""))
        assertFalse(Profiles.merge(null,base,null,emptyMap()).contains("input_player1_reserved_device"))
        val oversized=initial.replace("045e:02e0 Xbox Wireless Controller","遊".repeat(100))
        assertFalse(Profiles.merge(oversized,base,null,emptyMap()).contains("input_player1_reserved_device"))
    }
    @Test fun unknownCollidingProfilesAndUnexpectedIncludesAreNeverOverwritten() {
        assertThrows(IllegalArgumentException::class.java){Profiles.merge("video_smooth = \"false\"",base,xbox,emptyMap())}
        val initial=Profiles.merge(null,base,xbox,emptyMap())
        assertThrows(IllegalArgumentException::class.java){Profiles.merge(initial+"#include \"/other.cfg\"\n",base,xbox,emptyMap())}
        assertThrows(IllegalArgumentException::class.java){Profiles.merge(null,"/unsafe\npath",xbox,emptyMap())}
        assertThrows(IllegalArgumentException::class.java){Profiles.merge(initial+"x".repeat(Profiles.MAX_BYTES),base,xbox,emptyMap())}
    }
    @Test fun reconnectRecoveryNeverMergesPresentSameNameControllersAndCanBeDisabled() {
        val initial=Profiles.merge(null,base,xbox,emptyMap(),listOf("Xbox","Other pad"))
        assertTrue(initial.contains("android_input_disconnect_workaround = \"true\""))
        val duplicate=Profiles.merge(initial,base,xbox,emptyMap(),listOf("Xbox","Xbox"))
        assertTrue(duplicate.contains("android_input_disconnect_workaround = \"false\""))
        assertEquals(1,duplicate.lineSequence().count {it.startsWith("android_input_disconnect_workaround")})
        val disabled=Profiles.merge(initial,base,xbox,mapOf("retroarch_reconnect_auto" to "false"))
        assertTrue(disabled.contains("android_input_disconnect_workaround = \"false\""))
        assertTrue(Profiles.merge(duplicate,base,null,emptyMap(),emptyList()).contains("android_input_disconnect_workaround = \"true\""))
    }
    @Test fun modernXboxCorrectionIsCapabilityGatedAndDoesNotLeakToOtherControllers() {
        val modern=xbox.copy(modernXboxKeys=true,axes=setOf(11,14,17,18))
        val initial=Profiles.merge(null,base,modern,emptyMap())
        assertTrue(initial.contains("input_player1_select_btn = \"109\""))
        assertTrue(initial.contains("input_player1_start_btn = \"108\""))
        assertTrue(initial.contains("input_player1_y_btn = \"99\""))
        assertTrue(initial.contains("input_player1_l2_axis = \"+6\""))
        assertTrue(initial.contains("input_player1_r2_axis = \"+7\""))
        assertTrue(initial.contains("input_player1_r_x_plus_axis = \"+2\""))
        assertEquals(initial,Profiles.merge(initial,base,null,emptyMap()))
        for(pad in listOf(xbox,modern.copy(product=0x2fd),modern.copy(vendor=0x54c))) {
            val next=Profiles.merge(initial+"input_player2_start_btn = \"55\"\n",base,pad,emptyMap())
            assertFalse(next.contains("input_player1_start_btn"));assertFalse(next.contains("input_player1_l2_axis"))
            assertTrue(next.contains("input_player2_start_btn = \"55\""))
        }
        assertFalse(Profiles.merge(initial,base,modern,mapOf("retroarch_xbox_auto" to "false")).contains("input_player1_start_btn"))
        assertFalse(Profiles.merge(initial,base,modern,mapOf("retroarch_player1_auto" to "false")).contains("input_player1_start_btn"))
        val untouched=Profiles.merge(null,base,xbox,emptyMap())+"input_player1_start_btn = \"44\"\n"
        assertTrue(Profiles.merge(untouched,base,xbox,emptyMap()).contains("input_player1_start_btn = \"44\""))
        val noAxes=Profiles.merge(null,base,modern.copy(axes=emptySet()),emptyMap())
        assertFalse(noAxes.contains("input_player1_l2_axis"));assertFalse(noAxes.contains("input_player1_r_x_plus_axis"))
        val nativeAxes=Profiles.merge(null,base,xbox,emptyMap())+"input_player1_l2_axis = \"+4\"\ninput_player1_r_x_plus_axis = \"+5\"\n"
        val corrected=Profiles.merge(nativeAxes,base,modern.copy(axes=emptySet()),emptyMap())
        for(next in listOf(Profiles.merge(corrected,base,modern.copy(axes=emptySet()),emptyMap()),
            Profiles.merge(corrected,base,null,emptyMap()),Profiles.merge(corrected,base,xbox,emptyMap()),
            Profiles.merge(corrected,base,modern,mapOf("retroarch_xbox_auto" to "false")))) {
            assertTrue(next.contains("input_player1_l2_axis = \"+4\""))
            assertTrue(next.contains("input_player1_r_x_plus_axis = \"+5\""))
        }
    }
}
