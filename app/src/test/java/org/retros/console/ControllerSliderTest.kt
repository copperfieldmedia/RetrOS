package org.retros.console

import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.frontend.ControllerSlider
import org.retros.console.frontend.SettingSlider
import org.retros.console.theme.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ControllerSliderTest {
    @get:Rule(order = 0) val activityFixture = org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose=createAndroidComposeRule<ComponentActivity>()
    private var value by mutableFloatStateOf(.5f)
    private var finished=0
    private fun key(code: Int,dialog: Boolean=false,repeat: Int=0) {
        compose.runOnIdle {
            val callback=if(dialog)ShadowDialog.getLatestDialog().window!!.callback else compose.activity.window.callback
            val now=SystemClock.uptimeMillis()
            callback.dispatchKeyEvent(KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,repeat,0,39,0,0,InputDevice.SOURCE_GAMEPAD))
            callback.dispatchKeyEvent(KeyEvent(now,now+1,KeyEvent.ACTION_UP,code,0,0,39,0,0,InputDevice.SOURCE_GAMEPAD))
        }
        compose.waitForIdle()
    }
    @Test fun delayedSettingsEchoDoesNotLoseRapidControllerStepsAndExternalResetStillApplies() {
        val writes=mutableListOf<Float>()
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {
            ControllerSlider("Delayed setting",value,{writes.add(it)},0f..1f,Modifier.width(400.dp))
        }}
        compose.runOnIdle {compose.activity.window.decorView.requestFocusFromTouch()}
        compose.onNodeWithContentDescription("Delayed setting").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.runOnIdle {value=writes.first()};compose.waitForIdle()
        key(KeyEvent.KEYCODE_DPAD_RIGHT);assertEquals(.53f,writes.last(),.00001f)
        compose.runOnIdle {value=.8f};compose.waitForIdle()
        key(KeyEvent.KEYCODE_DPAD_LEFT);assertEquals(.79f,writes.last(),.00001f)
    }
    @Test fun arrowsAdjustAndVerticalNavigationEscapesWithoutChangingTheValue() {
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {Column(Modifier.width(400.dp)) {
            ConsoleButton("Before",{})
            ControllerSlider("Synthetic level",value,{value=it},0f..1f,onFinished={finished++})
            ConsoleButton("After",{})
        }}}
        compose.runOnIdle {compose.activity.window.decorView.requestFocusFromTouch()}
        compose.onNodeWithText("Before").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription("Synthetic level").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT);assertEquals(.51f,value,.00001f);assertEquals(1,finished)
        key(KeyEvent.KEYCODE_DPAD_RIGHT,repeat=1);assertEquals(.52f,value,.00001f)
        key(KeyEvent.KEYCODE_DPAD_LEFT);assertEquals(.51f,value,.00001f)
        key(KeyEvent.KEYCODE_DPAD_DOWN);compose.onNodeWithText("After").assertIsFocused();assertEquals(.51f,value,.00001f)
        key(KeyEvent.KEYCODE_DPAD_UP);compose.onNodeWithContentDescription("Synthetic level").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_UP);compose.onNodeWithText("Before").assertIsFocused();assertEquals(.51f,value,.00001f)
        compose.onNodeWithContentDescription("Synthetic level").performSemanticsAction(SemanticsActions.SetProgress){it(1f)}
        compose.onNodeWithContentDescription("Synthetic level").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        key(KeyEvent.KEYCODE_DPAD_RIGHT);assertEquals(1f,value,0f)
        compose.onNodeWithContentDescription("Synthetic level").performTouchInput {click(androidx.compose.ui.geometry.Offset(width*.25f,centerY))}
        compose.waitForIdle()
        assertTrue("Touching the first quarter should lower the slider: $value",value<.5f)
    }
    @Test fun wholeNumberAndColourStepsSurviveRoundTrips() {
        var count by mutableIntStateOf(12)
        var red by mutableIntStateOf(127)
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {Column(Modifier.width(400.dp)) {
            SettingSlider("Count",count.toFloat(),4f..28f,{count=it.toInt()},increment=1f)
            SettingSlider("Red",red/255f,0f..1f,{red=(it*255).roundToInt()},increment=1f/255f)
        }}}
        compose.runOnIdle {compose.activity.window.decorView.requestFocusFromTouch()}
        compose.onNodeWithContentDescription("Count").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        key(KeyEvent.KEYCODE_DPAD_RIGHT);assertEquals(13,count)
        key(KeyEvent.KEYCODE_DPAD_LEFT);assertEquals(12,count)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription("Red").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT);assertEquals(128,red)
        key(KeyEvent.KEYCODE_DPAD_LEFT);assertEquals(127,red)
    }
    @Test fun quickMenuWindowAcceptsJoystickAndConfirmDoesNotDismissOrEscape() {
        var dismissed=false
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {
            ConsoleOverlay({dismissed=true},{dismissed=true}) {Column(Modifier.width(400.dp)) {
                ControllerSlider("Dialog brightness",value,{value=it},.05f..1f,onFinished={finished++})
                ConsoleButton("Done",{})
            }}
        }}
        compose.runOnIdle {ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch()}
        compose.onNodeWithContentDescription("Dialog brightness").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        compose.runOnIdle {
            val now=SystemClock.uptimeMillis()
            val p=MotionEvent.PointerProperties().apply {id=0}
            val c=MotionEvent.PointerCoords().apply {setAxisValue(MotionEvent.AXIS_HAT_X,1f)}
            val event=MotionEvent.obtain(now,now,MotionEvent.ACTION_MOVE,1,arrayOf(p),arrayOf(c),0,0,1f,1f,39,0,InputDevice.SOURCE_JOYSTICK,0)
            try {ShadowDialog.getLatestDialog().window!!.callback.dispatchGenericMotionEvent(event)} finally {event.recycle()}
        }
        compose.waitForIdle();assertEquals(.51f,value,.00001f);assertEquals(1,finished)
        key(KeyEvent.KEYCODE_BUTTON_A,true);assertFalse(dismissed)
        compose.onNodeWithContentDescription("Dialog brightness").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_DOWN,true);compose.onNodeWithText("Done").assertIsFocused()
    }
}
