package org.retros.console.emulation.runtime

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeBackupPickersTest {
    @get:Rule(order = 0) val activityFixture = org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    private data class Launch(val requestCode: Int, val intent: Intent)
    private val launches = mutableListOf<Launch>()
    private val delivered = mutableListOf<Pair<NativeBackupRequest, Uri>>()
    private val rejected = mutableListOf<String>()
    private var sessionIdentity: String? = "launch-A:retained-session-1"
    private lateinit var controls: NativeBackupPickerControls
    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            launches += Launch(requestCode, contract.createIntent(compose.activity, input))
        }
    }
    private fun show(): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                controls = rememberNativeBackupPickers({ sessionIdentity }, { request, uri -> delivered += request to uri }, { rejected += it })
                Text("Slot ${controls.slot + 1}")
            }
        }
        compose.waitForIdle()
        return restoration
    }
    private fun launch(operation: NativeBackupOperation) {
        compose.runOnIdle { controls.launch(operation) }
        compose.waitForIdle()
    }
    private fun result(uri: Uri? = Uri.parse("content://test/backup")) {
        val captured = launches.last()
        compose.runOnIdle { registry.dispatchResult(captured.requestCode, if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, uri?.let { Intent().setData(it) }) }
        compose.waitForIdle()
    }

    @Test fun pendingImportRestoresCapturedSlotAcrossRecreationEvenAfterSelectionChanges() {
        val restoration = show()
        compose.runOnIdle { repeat(6) { controls.nextSlot() } }
        compose.waitForIdle()
        launch(NativeBackupOperation.IMPORT_STATE)
        compose.runOnIdle { controls.nextSlot() }
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Slot 8").assertExists()
        assertTrue(controls.pending)
        result()
        assertEquals(6, delivered.single().first.slot)
        assertEquals(NativeBackupOperation.IMPORT_STATE, delivered.single().first.operation)
        compose.onNodeWithText("Slot 7").assertExists()
        assertFalse(controls.pending)
        assertTrue(rejected.isEmpty())
    }

    @Test fun everyPickerRetainsItsOperationAndSessionThroughRecreation() {
        val restoration = show()
        compose.runOnIdle { repeat(3) { controls.nextSlot() } }
        compose.waitForIdle()
        for (operation in NativeBackupOperation.entries) {
            launch(operation)
            if (operation == NativeBackupOperation.EXPORT_STATE) assertEquals("retros-state-4.rsave", launches.last().intent.getStringExtra(Intent.EXTRA_TITLE))
            restoration.emulateSavedInstanceStateRestore()
            result()
            val request = delivered.last().first
            assertEquals(operation, request.operation)
            assertEquals(sessionIdentity, request.sessionIdentity)
            assertEquals(if (operation.usesSlot) 3 else null, request.slot)
        }
        assertEquals(4, delivered.size)
        assertTrue(rejected.isEmpty())
    }

    @Test fun replacedOrUnavailableSessionsRejectAllFourResultsBeforeAnySaveOperation() {
        val restoration = show()
        for (operation in NativeBackupOperation.entries) {
            sessionIdentity = "launch-A:retained-session-${operation.ordinal}"
            launch(operation)
            // A new retained owner after process replacement must not consume the old request.
            restoration.emulateSavedInstanceStateRestore()
            sessionIdentity = if (operation.ordinal % 2 == 0) "launch-B:new-session" else null
            result()
            assertFalse(controls.pending)
        }
        assertTrue(delivered.isEmpty())
        assertEquals(4, rejected.size)
    }

    @Test fun cancellationClearsPendingAndASecondPickerCannotReplaceCapturedRequest() {
        show()
        launch(NativeBackupOperation.IMPORT_STATE)
        launch(NativeBackupOperation.IMPORT_BATTERY)
        assertEquals(1, launches.size)
        result(null)
        assertFalse(controls.pending)
        assertTrue(delivered.isEmpty())
        launch(NativeBackupOperation.IMPORT_BATTERY)
        result()
        assertEquals(NativeBackupOperation.IMPORT_BATTERY, delivered.single().first.operation)
    }

    @Test fun pendingSerializationRejectsMalformedIdentityOperationAndSlot() {
        val original = NativeBackupRequest(NativeBackupOperation.IMPORT_STATE, "session-A", 6)
        assertEquals(original, NativeBackupRequest.parse(original.encode()))
        val resume=original.copy(slot=StateGallery.RESUME_SLOT)
        assertEquals(resume,NativeBackupRequest.parse(resume.encode()))
        for (invalid in listOf(
            JSONObject(original.encode()).put("schemaVersion", 2), JSONObject(original.encode()).put("slot", StateGallery.SLOT_COUNT),
            JSONObject(original.encode()).put("slot", "6"), JSONObject(original.encode()).put("slot", JSONObject.NULL),
            JSONObject(original.encode()).put("session", ""), JSONObject(original.encode()).put("operation", "DELETE_STATE"),
            JSONObject(original.encode()).put("operation", "IMPORT_BATTERY")
        )) assertThrows(Exception::class.java) { NativeBackupRequest.parse(invalid.toString()) }
    }
}
