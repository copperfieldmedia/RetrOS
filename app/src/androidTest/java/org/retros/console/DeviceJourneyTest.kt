package org.retros.console

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.*
import org.retros.console.theme.ThemeSpec

@RunWith(AndroidJUnit4::class)
class DeviceJourneyTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Before fun setup() {
        runBlocking {val k=GlobalContext.get();k.get<SettingsRepository>().theme(ThemeSpec(reducedMotion=true));k.get<LibraryRepository>().demo(true);k.get<SettingsRepository>().onboard(true)}
        compose.waitUntil(90_000) { compose.onAllNodesWithContentDescription("Home").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Home").performClick()
        compose.waitUntil(90_000) { compose.onAllNodesWithText("Game details").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun libraryDetailAndReturn() {
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").performTextInput("Lunar")
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").performClick()
        compose.onNodeWithText("Try demo launch").performClick()
        compose.onNodeWithText("Demo session").assertExists()
        compose.onNodeWithText("Return to console").performClick()
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.onNode(hasSetTextAction()).assertTextContains("Lunar")
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").assertIsDisplayed()
    }
}
