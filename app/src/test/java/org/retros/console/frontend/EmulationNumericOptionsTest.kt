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
@Config(sdk=[35],application=Application::class,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class EmulationNumericOptionsTest {
    @get:Rule(order=0) val activityFixture=org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order=1) val compose=createAndroidComposeRule<ComponentActivity>()
    private var values by mutableStateOf<Map<String,String>>(emptyMap())
    private var scope by mutableStateOf("core")
    private var stored: String?=null

    private fun show(options: String) {
        val schema=CoreOptionSchema.parse(JSONObject("""{"schemaVersion":1,"options":[$options]}"""))
        compose.setContent { ConsoleTheme(ThemeSpec(reducedMotion=true)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                schema.options.forEach { option ->
                    PersistedNumericCoreOption(option,values[option.key] ?: option.defaultValue,scope) { value ->
                        schema.validate(option.key,value)
                        stored=encodeNativeProfile(values+(option.key to value))
                        values=parseNativeProfile(stored,schema)
                    }
                }
            }
        } }
    }

    @Test fun decimalSliderRetainsPrecisionThroughTheActualProfileSerializer() {
        show("""{"key":"mix","label":"Mix","type":"decimal","default":"0.5","minimum":0,"maximum":1}""")
        compose.onNodeWithContentDescription("Mix").performSemanticsAction(SemanticsActions.SetProgress) {it(.123456f)}
        assertEquals("0.123456",values["mix"])
        assertEquals("0.123456",JSONObject(stored!!).getJSONObject("values").getString("mix"))
    }

    @Test fun narrowRestartOptionUsesExactValidatedTextAndScopeChangeDiscardsUnsavedDraft() {
        show("""{"key":"fine","label":"Fine value","type":"decimal","default":"0.12345675","minimum":0.12345671,"maximum":0.12345679,"restartRequired":true}""")
        compose.onNodeWithContentDescription("Fine value").assertDoesNotExist()
        compose.onNodeWithText("Fine value value").performTextReplacement("0.12345680")
        compose.onNodeWithText("Save Fine value").assertIsNotEnabled()
        assertNull(stored)
        compose.onNodeWithText("Fine value value").performTextReplacement("0.12345678")
        assertNull(stored)
        compose.runOnIdle {scope="game"}
        compose.onNodeWithText("Fine value value").assertTextContains("0.12345675")
        compose.onNodeWithText("Save Fine value").assertIsNotEnabled()
        compose.onNodeWithText("Fine value value").performTextReplacement("0.12345678")
        compose.onNodeWithText("Save Fine value").performClick()
        assertEquals("0.12345678",values["fine"])
        assertEquals("0.12345678",JSONObject(stored!!).getJSONObject("values").getString("fine"))
    }

    @Test fun integersBeyondFloatExactnessRetainEveryDigitOnEitherSideOfZero() {
        show("""
            {"key":"positive","label":"Positive count","type":"integer","default":"16777217","minimum":16777216,"maximum":16777220},
            {"key":"negative","label":"Negative count","type":"integer","default":"-16777217","minimum":-16777220,"maximum":-16777216}
        """)
        compose.onNodeWithContentDescription("Positive count").assertDoesNotExist()
        compose.onNodeWithText("Positive count value").performTextReplacement("16777219")
        compose.onNodeWithText("Save Positive count").performClick()
        compose.onNodeWithContentDescription("Negative count").assertDoesNotExist()
        compose.onNodeWithText("Negative count value").performTextReplacement("-16777219")
        compose.onNodeWithText("Save Negative count").performClick()
        assertEquals(mapOf("positive" to "16777219","negative" to "-16777219"),values)
    }

    @Test fun roundedOutwardBoundsAndFixedNumericRangesDoNotCreateInvalidSliders() {
        show("""
            {"key":"positive","label":"Positive limit","type":"decimal","default":"0.123456715","minimum":0.123456711,"maximum":0.123456719},
            {"key":"negative","label":"Negative limit","type":"decimal","default":"-0.123456715","minimum":-0.123456719,"maximum":-0.123456711},
            {"key":"fixed","label":"Fixed count","type":"integer","default":"3","minimum":3,"maximum":3}
        """)
        compose.onNodeWithContentDescription("Positive limit").assertDoesNotExist()
        compose.onNodeWithText("Positive limit value").performTextReplacement("0.123456718")
        compose.onNodeWithText("Save Positive limit").performClick()
        compose.onNodeWithContentDescription("Negative limit").assertDoesNotExist()
        compose.onNodeWithText("Negative limit value").performTextReplacement("-0.123456718")
        compose.onNodeWithText("Save Negative limit").performClick()
        compose.onNodeWithContentDescription("Fixed count").assertDoesNotExist()
        compose.onNodeWithText("Fixed count value").performScrollTo().performTextReplacement("4")
        compose.onNodeWithText("Save Fixed count").performScrollTo().assertIsNotEnabled()
        assertEquals(mapOf("positive" to "0.123456718","negative" to "-0.123456718"),values)
    }
}
