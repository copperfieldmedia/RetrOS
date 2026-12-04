package org.retros.console.frontend

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.retros.console.AppViewModel
import org.retros.console.MainActivity
import org.retros.console.data.LibraryRepository
import org.retros.console.data.SettingsRepository
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.retros.console.emulation.runtime.NativeRuntime
import org.retros.console.emulation.settings.HostSettingsLayers
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class EmulationNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Before fun prepare() {
        runBlocking {
            val koin = GlobalContext.get()
            koin.get<SettingsRepository>().theme(ThemeSpec(reducedMotion = true))
            koin.get<LibraryRepository>().demo(true)
            koin.get<SettingsRepository>().onboard(true)
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Game details").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Open Emulation"))
        compose.onNodeWithContentDescription("Open Emulation").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Checking packaged cores…").fetchSemanticsNodes().isEmpty() }
    }
    @After fun cleanup() { stopKoin() }
    private fun scroll(label: String) { compose.onNodeWithTag("Page scroll").performScrollToNode(hasText(label)) }
    private fun mainKey(code: Int) {
        compose.runOnIdle { for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) compose.activity.dispatchKeyEvent(KeyEvent(action, code)) }
        compose.waitForIdle()
    }

    @Test fun controllerSelectionPersistsCoreLayerAndResetRestoresInheritedPalette() {
        compose.onAllNodesWithText("Core options").onFirst().performClick()
        scroll("greyscale")
        compose.onNodeWithText("greyscale").performClick()
        compose.runOnIdle { ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch() }
        compose.onNodeWithText("lime").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.runOnIdle {
            val window = ShadowDialog.getLatestDialog().window!!
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) window.callback.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_BUTTON_A))
        }
        val key = NativeRuntime.profileKey("sameboy", CoreSettingsLayer.CORE, "sameboy")
        compose.waitUntil(10_000) {
            val raw = ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values[key]
            raw != null && JSONObject(raw).getJSONObject("values").optString("sameboy_mono_palette") == "lime"
        }
        compose.onNodeWithText("Effective: lime · core").assertExists()
        scroll("Inherit Monochrome palette")
        compose.onNodeWithText("Inherit Monochrome palette").performClick()
        compose.waitUntil(10_000) {
            val raw = ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values[key]
            raw != null && !JSONObject(raw).getJSONObject("values").has("sameboy_mono_palette")
        }
        compose.onNodeWithText("Effective: greyscale · core default").assertExists()
        mainKey(KeyEvent.KEYCODE_BUTTON_B)
        scroll("CONSOLE  /  SETTINGS")
        compose.onNodeWithText("CONSOLE  /  SETTINGS").assertExists()
    }

    @Test fun externalSetupIsReachableAndControllerBackReturnsToUnifiedEmulation() {
        compose.onNodeWithText("Advanced").performClick()
        scroll("External emulator setup")
        compose.onNodeWithText("External emulator setup").performClick()
        compose.onNodeWithText("CONSOLE  /  EMULATORS").assertExists()
        mainKey(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("CONSOLE  /  EMULATION").assertExists()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Checking packaged cores…").fetchSemanticsNodes().isEmpty() }
        scroll("External emulator setup")
        compose.onNodeWithText("External emulator setup").assertIsDisplayed()
    }

    @Test fun hostSettingsCanBeSavedBeforeLaunchAndGameScopeRequiresARealGame() {
        compose.onNodeWithText("Host settings").performClick()
        scroll("16:9")
        compose.onNodeWithText("16:9").performClick()
        val key = HostSettingsLayers.storageKey("sameboy", CoreSettingsLayer.CORE, "sameboy")
        compose.waitUntil(10_000) {
            val raw = ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values[key]
            raw != null && HostSettingsLayers.parsePatch(raw).values["aspect"] == "16:9"
        }
        val saved = ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values.getValue(key)
        assertEquals(mapOf("aspect" to "16:9"), HostSettingsLayers.parsePatch(saved).values)
        scroll("Reset this scope to inherited settings")
        compose.onNodeWithText("Reset this scope to inherited settings").performClick()
        compose.waitUntil(10_000) {
            val raw = ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values[key]
            raw != null && HostSettingsLayers.parsePatch(raw).values.isEmpty()
        }
        scroll("Game")
        compose.onNodeWithText("Game").performClick()
        compose.onNodeWithText("Import a matching game to create a game profile.").assertExists()
        compose.onNodeWithText("Choose game").assertIsNotEnabled()
        compose.onNode(hasText("Core") and hasClickAction()).performClick()
        compose.onNodeWithText("GAME SETTINGS").assertExists()
        assertTrue(ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values.keys.none { it.startsWith("native.host.v1.sameboy.game.") })
    }
}
