package org.retros.console

import android.net.Uri
import android.provider.DocumentsContract
import android.view.InputDevice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.SettingsRepository
import org.retros.console.emulator.RetroArchControllers
import org.retros.console.input.PhysicalControllers

/** Opt-in, read-only check. Reports only controller keys; never exports the profile. */
@RunWith(AndroidJUnit4::class)
class RetroArchControllerDeviceTest {
    @Test fun preparedPrivateProfileMatchesConnectedController() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.controllers")=="true")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val options=GlobalContext.get().get<SettingsRepository>().settings.first().values
        val tree=Uri.parse(requireNotNull(options["retroarch_cores_com.retroarch"]))
        val uri=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree)+"/"+RetroArchControllers.FILE)
        val text=context.contentResolver.openInputStream(uri)!!.bufferedReader().use {it.readText()}
        val selected=RetroArchControllers.choose(InputDevice.getDeviceIds().asIterable().mapNotNull { id -> InputDevice.getDevice(id)?.let {
            if(PhysicalControllers.isGamepad(it.sources,it.isVirtual)) RetroArchControllers.Companion.Pad(it.id,it.controllerNumber,it.vendorId,it.productId,it.name,it.hasKeys(*RetroArchControllers.MODERN_XBOX_KEYS).all {present->present}) else null
        }})
        assertNotNull("Connect a physical gamepad before running this check",selected)
        assertTrue("Profile has ownership marker",RetroArchControllers.owned(text))
        assertTrue("Profile contains connected controller identity",text.contains("input_player1_reserved_device = \"${RetroArchControllers.reservation(selected!!)}\""))
        assertTrue("Native menu combo is prepared",text.contains("input_menu_toggle_gamepad_combo = \"4\""))
        assertTrue("Overlay hiding is prepared",text.contains("input_overlay_hide_when_gamepad_connected = \"true\""))
        if(selected.vendor==0x45e && selected.product==0x2e0 && selected.modernXboxKeys) {
            assertTrue("Modern Xbox Start is prepared",text.contains("input_player1_start_btn = \"108\""))
            assertTrue("Modern Xbox Select is prepared",text.contains("input_player1_select_btn = \"109\""))
        }
    }
}
