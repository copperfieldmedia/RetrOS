package org.retros.console.frontend

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.retros.console.emulation.settings.HostSettings
import org.retros.console.input.consoleKeyEvent
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeHostSettingsPanelTest {
    @get:Rule(order = 0) val activityFixture = org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    private var settings by mutableStateOf(HostSettings())
    private var scope by mutableStateOf(CoreSettingsLayer.SESSION)
    private var resets = 0
    private fun show(coreId: String?=null) {
        compose.setContent { ConsoleTheme(ThemeSpec(reducedMotion = true)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                NativeHostSettingsPanel(settings, scope, { settings = it }, { scope = it }, { resets++ },coreId=coreId)
            }
        } }
        compose.runOnIdle { compose.activity.window.decorView.requestFocusFromTouch() }
    }
    private fun key(code: Int, dialog: Boolean = false) {
        compose.runOnIdle {
            val window = if (dialog) ShadowDialog.getLatestDialog().window!! else compose.activity.window
            // NativeGameActivity maps the main window through consoleKeyEvent; dialogs install that routing themselves.
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(action, code)
                (if (dialog) event else consoleKeyEvent(event))?.let(window.callback::dispatchKeyEvent)
            }
        }
        compose.waitForIdle()
    }

    @Test fun controllerAdjustsAnImmutableSnapshotAndSelectsScopeWithoutPersistingIt() {
        show()
        val original = settings
        compose.onNodeWithContentDescription("Stick dead zone").performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(.4f, settings.deadZone, .00001f)
        assertEquals(.35f, original.deadZone, .00001f)
        compose.onNodeWithText("Game").performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        key(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(CoreSettingsLayer.GAME, scope)
        compose.onNodeWithText("Reset this scope to inherited settings").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        key(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, resets)
        assertEquals(.4f, settings.deadZone, .00001f)
    }

    @Test fun dolphinAudioKeepsWorkingVolumeButDoesNotOfferAnIneffectiveLatencySlider() {
        show("dolphin")
        compose.onNodeWithText("Audio latency is managed automatically by Dolphin's Android audio backend.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Audio latency").assertDoesNotExist()
        compose.onNodeWithContentDescription("Game audio volume").performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) {it()}
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(.95f,settings.audioVolume,.00001f)
    }

    @Test fun gameplayRemapCannotCaptureFrontendConfirmAndBackStillCancelsChooser() {
        show()
        compose.onNodeWithText("Maps to · A").performScrollTo().performClick()
        compose.runOnIdle { ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch() }
        key(KeyEvent.KEYCODE_BUTTON_B, true)
        assertEquals(8, settings.inputMapping[KeyEvent.KEYCODE_BUTTON_A])
        compose.onNodeWithText("Maps to · A").performClick()
        compose.runOnIdle { ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch() }
        compose.onNodeWithText("Not mapped").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        key(KeyEvent.KEYCODE_BUTTON_A, true)
        assertFalse(settings.inputMapping.containsKey(KeyEvent.KEYCODE_BUTTON_A))
        compose.onNodeWithText("Maps to · Not mapped").assertExists()
        compose.onNodeWithText("Restore default input mapping").performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        key(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(HostSettings.defaultInputMapping, settings.inputMapping)
    }
}
