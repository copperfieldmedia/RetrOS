package org.retros.console.frontend

import android.app.Application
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
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulation.catalog.CoreOptionSchema
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeCoreOptionsPanelTest {
    @get:Rule(order = 0) val activityFixture = org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    private var values by mutableStateOf<Map<String, String>>(emptyMap())
    private val schema get() = CoreOptionSchema.parse(JSONObject("""{"schemaVersion":1,"options":[
        {"key":"frames","label":"Frames skipped","type":"integer","default":"0","minimum":0,"maximum":10},
        {"key":"mix","label":"Mix","type":"decimal","default":"0.5","minimum":0,"maximum":1},
        {"key":"enabled","label":"Enabled","type":"boolean","default":"true"},
        {"key":"mode","label":"Mode","type":"choice","default":"fast","choices":["fast","slow"]},
        {"key":"label","label":"Label","type":"text","default":"Player","maxLength":12},
        {"key":"model","label":"Hardware model","type":"choice","default":"Auto","choices":["Auto","Manual"],"restartRequired":true}
    ]}"""))
    private fun show() {
        val options = schema
        compose.setContent { ConsoleTheme(ThemeSpec(reducedMotion = true)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                NativeCoreOptionsPanel(options, values) { key, value -> options.validate(key, value); values = values + (key to value) }
            }
        } }
    }

    @Test fun numericAndBooleanOptionsUseTypedControlsAndOnlyChoicesOpenAChooser() {
        show()
        compose.onNodeWithContentDescription("Frames skipped").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        assertEquals("3", values["frames"])
        compose.onAllNodesWithText("Frames skipped").assertCountEquals(1)
        compose.onNodeWithContentDescription("Mix").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(.25f) }
        assertEquals("0.25", values["mix"])
        compose.onNodeWithContentDescription("Enabled").performScrollTo().performClick()
        assertEquals("false", values["enabled"])
        compose.onAllNodesWithText("Enabled").assertCountEquals(1)
        compose.onNodeWithText("fast").performScrollTo().performClick()
        compose.onNodeWithText("slow").performClick()
        assertEquals("slow", values["mode"])
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test fun textRequiresExplicitApplyAndRestartOptionsAreClearlyMarkedInTheirTab() {
        show()
        compose.onNodeWithText("Label value").performScrollTo().performTextReplacement("New name")
        assertFalse(values.containsKey("label"))
        compose.onNodeWithText("Apply Label").performScrollTo().performClick()
        assertEquals("New name", values["label"])
        compose.onNodeWithText("System").performScrollTo().performClick()
        compose.onNodeWithText("Requires game restart").performScrollTo().assertIsDisplayed()
        assertFalse(values.containsKey("model"))
        compose.onNodeWithText("Auto").performScrollTo().performClick()
        compose.onNodeWithText("Manual").performClick()
        assertEquals("Manual",values["model"])
    }

    @Test fun narrowDecimalUsesExactTextWhenFloatStepsOrEncodingCannotRepresentValidChanges() {
        val options = CoreOptionSchema.parse(JSONObject("""{"schemaVersion":1,"options":[
            {"key":"fine","label":"Fine value","type":"decimal","default":"0.12345675","minimum":0.12345671,"maximum":0.12345679}
        ]}"""))
        compose.setContent { ConsoleTheme(ThemeSpec(reducedMotion = true)) {
            NativeCoreOptionsPanel(options, values) { key, value -> options.validate(key, value); values = values + (key to value) }
        } }
        compose.onNodeWithContentDescription("Fine value").assertDoesNotExist()
        compose.onNodeWithText("Fine value value").performTextReplacement("0.12345678")
        compose.onNodeWithText("Apply Fine value").performClick()
        assertEquals("0.12345678", values["fine"])
    }

    @Test fun searchFindsSettingsOutsideTheSelectedTabAndAllListsEveryGroup() {
        val options=CoreOptionSchema.parse(JSONObject("""{"schemaVersion":1,"options":[
            ${ (1..10).joinToString(",") { n -> """{"key":"setting$n","label":"Option $n","type":"boolean","default":"false","group":"${if(n<6)"Graphics" else "CPU"}"}""" } }
        ]}"""))
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                NativeCoreOptionsPanel(options,values) {key,value -> values=values+(key to value)}
            }
        }}
        compose.onNodeWithText("5 of 10 options").assertExists()
        compose.onNodeWithText("Find core setting").performTextReplacement("setting9")
        compose.onNodeWithText("1 of 10 options").assertExists()
        compose.onNodeWithContentDescription("Option 9").performScrollTo().performClick()
        assertEquals("true",values["setting9"])
        compose.onNodeWithText("All").performScrollTo().performClick()
        compose.onNodeWithText("10 of 10 options").assertExists()
        compose.onNodeWithContentDescription("Option 10").performScrollTo().assertExists()
    }
}
