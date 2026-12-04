package org.retros.console

import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.*
import org.junit.runner.RunWith
import org.retros.console.data.Settings
import org.retros.console.data.SettingsRepository
import org.retros.console.display.*
import org.retros.console.input.ControllerBindings
import org.retros.console.theme.ThemeSpec

/** Run against the console's real window on either the built-in display or HDMI. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class AppearanceControlsDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings by lazy { SettingsRepository(context) }
    private lateinit var original: Settings
    private var scenario: ActivityScenario<MainActivity>? = null
    private var frontendOpened = false

    @Before fun launch() {
        original = runBlocking { settings.settings.first() }
        Assume.assumeTrue("Set up RetrOS first", original.onboarded)
        runBlocking {
            settings.theme(ThemeSpec(reducedMotion = true))
            settings.option(INTERFACE_SCALE_OPTION, "1.0")
        }
        val display = preferredDisplay(ConsoleDock.preference(context), 0, DisplayRouting.outputs(context))
        val activity = if (display > 0) HdmiConsoleActivity::class.java else MainActivity::class.java
        val entry = Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("retros.retry_startup", true)
        scenario = ActivityScenario.launch(entry, ConsoleDock.options(display))
        ui.waitUntil(30_000) { ui.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
        frontendOpened = true
    }

    @After fun restore() {
        ui.mainClock.autoAdvance = true
        try { scenario?.close() } finally {
            if (::original.isInitialized && original.onboarded) runBlocking {
                if (frontendOpened) org.retros.console.startup.StartupGuard.healthy(context)
                settings.theme(original.theme)
                val size = original.values[INTERFACE_SCALE_OPTION]
                if (size == null) settings.clearOption(INTERFACE_SCALE_OPTION) else settings.option(INTERFACE_SCALE_OPTION, size)
                val restored = settings.settings.first()
                Assert.assertEquals(original.theme, restored.theme)
                Assert.assertEquals(size, restored.values[INTERFACE_SCALE_OPTION])
            }
        }
    }

    private fun open(page: String) {
        ui.onNodeWithContentDescription("Settings").performClick()
        val matcher = hasContentDescription("Open $page")
        ui.onNodeWithTag("Page scroll").performScrollToNode(matcher)
        ui.onNode(matcher).performClick()
    }

    @Test fun backupActionsStayGroupedAndRemainReachableWithTheController() {
        open("Backups")
        ui.onNodeWithText("Save states").performScrollTo().performClick()
        ui.onNodeWithText("All native save slots, names and previews.").assertExists()
        for((save,restore) in listOf("Save backup to device" to "Restore backup","Back up artwork" to "Import artwork backup")) {
            val saveNode=ui.onNodeWithText(save)
            val restoreNode=ui.onNodeWithText(restore)
            focus(saveNode)
            focus(restoreNode)
            val a=saveNode.fetchSemanticsNode().boundsInWindow
            val b=restoreNode.fetchSemanticsNode().boundsInWindow
            if(a.height>0 && b.height>0) Assert.assertTrue("Expected space between $save and $restore",
                a.right+1f<b.left || a.bottom+1f<b.top)
        }
    }

    private fun waitFor(description: String, check: (Settings) -> Boolean): Settings = runBlocking {
        withTimeoutOrNull(10_000) { settings.settings.first(check) } ?: run {
            val state = settings.settings.first()
            throw AssertionError("Expected $description; got ${state.theme.accent}, ${state.theme.secondary}, UI scale ${interfaceScale(state.values)}")
        }
    }

    private fun focus(node: SemanticsNodeInteraction) {
        scenario!!.onActivity { it.window.decorView.requestFocusFromTouch() }
        node.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        node.assertIsFocused()
    }

    private fun stick(x: Float, y: Float, hatX: Float = 0f, hatY: Float = 0f) {
        scenario!!.onActivity { activity ->
            val coords = MotionEvent.PointerCoords().apply {
                this.x=x; this.y=y
                setAxisValue(MotionEvent.AXIS_HAT_X,hatX)
                setAxisValue(MotionEvent.AXIS_HAT_Y,hatY)
            }
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1,
                arrayOf(MotionEvent.PointerProperties().apply { id=0 }), arrayOf(coords),
                0, 0, 1f, 1f, -1, 0, InputDevice.SOURCE_JOYSTICK, 0)
            try { activity.dispatchGenericMotionEvent(event) } finally { event.recycle() }
        }
    }

    private fun key(code: Int) {
        scenario!!.onActivity { activity ->
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                activity.dispatchKeyEvent(KeyEvent(now, now, action, code, 0, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        }
        ui.waitForIdle()
    }

    @Test fun thumbstickPreviewsImmediatelyConfirmSavesAndTouchEditsTheOtherColour() {
        open("Appearance")
        val wheel = ui.onNodeWithContentDescription("Main colour wheel")
        focus(wheel)
        val before = wheel.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        ui.mainClock.autoAdvance = false
        try {
            stick(.75f, .85f)
            ui.mainClock.advanceTimeBy(400)
        } finally { stick(0f, 0f); ui.mainClock.autoAdvance = true }
        wheel.assertIsFocused()
        Assert.assertNotEquals(before, wheel.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        Assert.assertEquals(ThemeSpec().accent, runBlocking { settings.settings.first().theme.accent })
        stick(0f, 0f, hatX = -1f)
        stick(0f, 0f)
        key(ControllerBindings.config.value.confirm)
        val adjusted = waitFor("a custom main colour") { it.theme.name=="Custom" }.theme.accent
        Assert.assertNotEquals(ThemeSpec().accent, adjusted)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_BUTTON_THUMBL)
        val main = waitFor("the stick press to apply brightness") { it.theme.accent != adjusted }.theme.accent
        stick(0f, 0f, hatY = -1f)
        stick(0f, 0f)
        wheel.assertIsNotFocused()
        ui.onNode(hasText("Highlight") and hasClickAction()).performScrollTo().performClick()
        val highlight = ui.onNodeWithContentDescription("Highlight wheel")
        highlight.performScrollTo().performTouchInput { click(Offset(centerX + width * .39f, centerY)) }
        Assert.assertEquals(main, waitFor("a red highlight") { it.theme.secondary=="#FF0000" }.theme.accent)
        // The black endpoint of the integrated brightness ring is at 135 degrees.
        highlight.performTouchInput { click(Offset(centerX - width * .322f, centerY + height * .322f)) }
        waitFor("a black highlight") { it.theme.secondary=="#000000" }
    }

    @Test fun sizeChangesLayoutBelowOneHundredAndQuickMenuSharesTheValue() {
        open("Display")
        val preset = ui.onNodeWithContentDescription("Interface size: 75%")
        val baseline = preset.performScrollTo().fetchSemanticsNode().size.height
        preset.performClick()
        waitFor("75% from the Display preset") { interfaceScale(it.values)==.75f }
        ui.waitUntil(7_000) { preset.fetchSemanticsNode().size.height < baseline*.85f }
        ui.onNodeWithContentDescription("Quick menu").performClick()
        val slider = ui.onNode(hasContentDescription("UI size") and hasAnyAncestor(isDialog()))
        slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(.95f) }
        waitFor("95% from the Quick Menu slider") { interfaceScale(it.values)==.95f }
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithContentDescription("Interface size: 100%").performScrollTo().performClick()
        waitFor("the 100% default") { interfaceScale(it.values)==1f }
    }
}
