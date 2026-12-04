package org.retros.console.frontend

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.theme.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class,qualifiers="w360dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ConsoleKeyboardTest {
    @get:Rule(order=0) val fixture=org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order=1) val compose=createAndroidComposeRule<ComponentActivity>()
    private var value by mutableStateOf("Original")
    private fun show() {compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {
        Column(Modifier.fillMaxSize()) {ConsoleTextField(value,{value=it},Modifier.testTag("entry"),label={Text("Name")},singleLine=true)}
    }}}
    @Test fun focusingDoesNotOpenKeyboardAndCancelDiscardsTheDraft() {
        show();compose.onNodeWithTag("entry").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithTag("entry").performClick();compose.onNodeWithText("q").performClick()
        compose.onNodeWithText("Cancel").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("Original",value);compose.onNodeWithText("Done").assertDoesNotExist()
    }
    @Test fun narrowKeyboardCommitsAtTheCursorAndKeepsActionsReachable() {
        show();compose.onNodeWithTag("entry").performClick()
        compose.onNodeWithText("Clear").performScrollTo().performClick()
        compose.onNodeWithText("q").performScrollTo().performClick();compose.onNodeWithText("w").performClick()
        compose.onNodeWithText("←").performScrollTo().performClick()
        compose.onNodeWithText("e").performScrollTo().performClick()
        compose.onNodeWithText("Done").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("qew",value)
    }
    @Test fun editorPreservesWholeUnicodeCharactersAtTheLengthLimit() {
        val emoji="\uD83C\uDFAE"
        assertEquals(ConsoleEdit("A"),ConsoleEdit("A"+emoji).backspace())
        assertEquals(1,ConsoleEdit("A"+emoji).move(-1).cursor)
        assertEquals("a".repeat(4095),ConsoleEdit("a".repeat(4095)).insert(emoji).text)
    }
}
