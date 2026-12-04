package org.retros.console

import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.frontend.SelectionDialog
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

/** Synthetic options only. These tests never launch the real app or read accounts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="w1280dp-h720dp-land-mdpi", application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ControllerDialogTest {
    @get:Rule(order = 0) val activityFixture = ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose = createComposeRule()
    @Test @Config(qualifiers="w360dp-h400dp-port-mdpi")
    fun scaledShortWindowDialogKeepsLongMessageScrollableAndButtonsAccessible() {
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true,textScale=1.4f),uiScale=2f) {
            org.retros.console.theme.ConsoleDialog(onDismissRequest={},title={Text("Check details")},
                text={androidx.compose.foundation.layout.Column {repeat(18){Text("Detail $it")};Text("Final detail")}},
                confirmButton={org.retros.console.theme.ConsoleButton("Continue",{})})
        }}
        compose.onNodeWithText("Continue").assertIsDisplayed()
        compose.onNodeWithText("Final detail").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle,"RetrOS dialog")).assertExists()
    }
    private var visible by mutableStateOf(true)
    private var chosen: String? = null
    private var dismissals = 0

    private fun show(count: Int = 3) {
        compose.setContent {
            ConsoleTheme(ThemeSpec(reducedMotion=true)) {
                Text("Parent collection")
                if (visible) SelectionDialog("Synthetic system chooser", (1..count).map { it.toString() to "Option $it" }, "",
                    { chosen = it; visible = false }, { dismissals++; visible = false })
            }
        }
        compose.onNodeWithText("Synthetic system chooser").assertExists()
        compose.runOnIdle {
            // Compose key injection bypasses the platform stage that leaves touch
            // mode. Set the dialog window's mode, never a particular focus target.
            ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch()
        }
    }

    private fun nativeKey(code: Int, source: Int = InputDevice.SOURCE_GAMEPAD) {
        compose.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog()
            val time = SystemClock.uptimeMillis()
            dialog.window!!.callback.dispatchKeyEvent(KeyEvent(time,time,KeyEvent.ACTION_DOWN,code,0,0,31,0,0,source))
            dialog.window!!.callback.dispatchKeyEvent(KeyEvent(time,time+1,KeyEvent.ACTION_UP,code,0,0,31,0,0,source))
        }
        compose.waitForIdle()
    }

    private fun downTo(label: String, maximum: Int = 20) {
        var count = 0
        val focusPath = mutableListOf<String>()
        while (compose.onAllNodes(hasText(label) and isFocused()).fetchSemanticsNodes().isEmpty() && count++ < maximum) {
            nativeKey(KeyEvent.KEYCODE_DPAD_DOWN)
            focusPath += compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text } }
        }
        if (compose.onAllNodes(hasText(label) and isFocused()).fetchSemanticsNodes().isEmpty()) println("Synthetic dialog focus path to $label: $focusPath")
        compose.onNodeWithText(label).assertIsFocused().assertIsDisplayed()
    }

    @Test fun gamepadBClosesTheDialogWithoutChoosingAnOption() {
        show()
        nativeKey(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithText("Synthetic system chooser").assertDoesNotExist()
        compose.onNodeWithText("Parent collection").assertExists()
        assertNull(chosen)
        assertEquals(1,dismissals)
        compose.runOnIdle {
            val closed=ShadowDialog.getLatestDialog()
            assertSame("Closing a dialog must restore its original Window.Callback",closed,closed.window!!.callback)
        }
    }

    @Test fun gamepadAChoosesTheNaturallyFocusedOption() {
        show()
        downTo("Option 2")
        nativeKey(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Synthetic system chooser").assertDoesNotExist()
        assertEquals("2",chosen)
        assertEquals(0,dismissals)
    }

    @Test fun dpadTraversesBeyondTheInitiallyVisibleOptionsAndConfirms() {
        show(40)
        downTo("Option 35",50)
        nativeKey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("35",chosen)
        compose.onNodeWithText("Synthetic system chooser").assertDoesNotExist()
    }

    @Test fun escapeDismissesWithoutChoosing() {
        show()
        nativeKey(KeyEvent.KEYCODE_ESCAPE,InputDevice.SOURCE_KEYBOARD)
        compose.onNodeWithText("Synthetic system chooser").assertDoesNotExist()
        assertNull(chosen)
        assertEquals(1,dismissals)
    }

    @Test fun joystickMovesFocusInsideTheDialogWithADeadZone() {
        show()
        downTo("Option 1")
        var time=SystemClock.uptimeMillis()
        fun motion(y: Float) {
            time+=400
            compose.runOnIdle {
                val properties=MotionEvent.PointerProperties().apply {id=0;toolType=MotionEvent.TOOL_TYPE_UNKNOWN}
                val coords=MotionEvent.PointerCoords().apply {setAxisValue(MotionEvent.AXIS_Y,y)}
                val event=MotionEvent.obtain(time,time,MotionEvent.ACTION_MOVE,1,arrayOf(properties),arrayOf(coords),0,0,1f,1f,31,0,InputDevice.SOURCE_JOYSTICK,0)
                try {ShadowDialog.getLatestDialog().window!!.callback.dispatchGenericMotionEvent(event)} finally {event.recycle()}
            }
            compose.waitForIdle()
        }
        motion(.1f)
        compose.onNodeWithText("Option 1").assertIsFocused()
        motion(.9f)
        compose.onNodeWithText("Option 2").assertIsFocused()
        motion(0f)
        motion(.9f)
        compose.onNodeWithText("Option 3").assertIsFocused()
        nativeKey(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("3",chosen)
    }
}
