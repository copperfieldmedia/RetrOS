package org.retros.console.frontend

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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
class NativeNoticeBrowserTest {
    @get:Rule(order = 0) val activityFixture = org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    private fun key(code: Int) {
        compose.runOnIdle {
            val window = ShadowDialog.getLatestDialog().window!!
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) window.callback.dispatchKeyEvent(KeyEvent(action, code))
        }
        compose.waitForIdle()
    }

    @Test fun controllerCanReadScrollPageAndBackOutOfFullToolchainNotice() {
        var open by mutableStateOf(true)
        compose.setContent { ConsoleTheme(ThemeSpec(reducedMotion = true)) { if (open) NativeNoticeBrowser { open = false } } }
        compose.waitUntil(15_000) { compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Android NDK / LLVM"))
        compose.onNodeWithText("Android NDK / LLVM").performClick()
        compose.onNodeWithText("android-ndk-r28c-toolchain-NOTICE.txt").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("Notice text").fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch() }
        compose.onNodeWithContentDescription("Notice text").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        val scroll = compose.onNodeWithContentDescription("Notice text").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(scroll.value() > 0f)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("Next page").assertIsFocused()
        key(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNode(hasText("Page 2 of", substring = true)).assertExists()
        key(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("Android NDK / LLVM notices").assertExists()
        assertTrue(open)
        key(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("Native component notices").assertExists()
        key(KeyEvent.KEYCODE_BUTTON_B)
        assertFalse(open)
    }
}
