package org.retros.console

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.*
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.retros.console.data.*
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@OptIn(ExperimentalTestApi::class)
class FrontendTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Before fun prepare() {
        runBlocking { val k=GlobalContext.get();k.get<SettingsRepository>().theme(ThemeSpec(reducedMotion=true));k.get<LibraryRepository>().demo(true);k.get<SettingsRepository>().onboard(true) }
        compose.waitUntil(15000) {compose.onAllNodesWithText("Game details").fetchSemanticsNodes().isNotEmpty()}
    }
    @After fun cleanup() {stopKoin()}
    private fun awaitSettings(predicate: (Settings)->Boolean): Settings {
        // Observe the app's active collector while draining Compose/Main, then
        // independently verify DataStore. A second suspended IO collector can
        // starve Main continuations under Robolectric's paused dispatcher.
        try {
            compose.waitUntil(10_000) {
                compose.runOnIdle {}
                predicate(androidx.lifecycle.ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value)
            }
            return runBlocking {withTimeout(5_000){GlobalContext.get().get<SettingsRepository>().settings.first(predicate)}}
        } catch(e: Throwable) {
            runCatching {screenshot("settings-timeout")}
            throw e
        }
    }
    private fun screenshot(name: String) {
        val target=File("../artifacts/screenshots").apply {mkdirs()}.resolve(name+".png")
        compose.runOnIdle {
            val view=compose.activity.window.decorView
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }
    @Test fun everySettingsDestinationOpensWithItsOwnContentAndTheOriginalTabBar() {
        val routes=listOf("Help","Console mode","Appearance","Background Studio","Display","Folders","Transfers","Emulation",
            "Accounts","Batch artwork","Backups","Pause controls","PC & Android games","Controllers","Diagnostics","About")
        for (route in routes) {
            compose.onNodeWithContentDescription("Settings").performClick()
            val tile=hasContentDescription("Open $route")
            compose.onNodeWithTag("Page scroll").performScrollToNode(tile)
            compose.onNode(tile).performClick()
            compose.onNodeWithText("CONSOLE  /  ${route.uppercase()}").assertIsDisplayed()
            compose.onNodeWithContentDescription("Library").assertIsDisplayed()
            screenshot("polish-"+route.lowercase().replace(Regex("[^a-z]+"),"-"))
            if(route=="Controllers") {
                compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("Touch controls"))
                compose.onNodeWithText("Touch controls").performClick()
                compose.onNodeWithText("CONSOLE  /  TOUCH CONTROLS").assertIsDisplayed()
                screenshot("polish-touch-controls")
            }
        }
    }

    @Test @Config(qualifiers="w960dp-h580dp-land-mdpi") fun fixedTabsAcceptATouchFromGameDetails() {
        compose.onNodeWithText("Game details").performClick()
        compose.onNodeWithText("Try demo launch").assertExists()
        compose.onNodeWithContentDescription("Library").performTouchInput { click(center) }
        compose.onNodeWithText("Search games").assertIsDisplayed()
        compose.onNodeWithContentDescription("Quick menu").performTouchInput { click(center) }
        compose.onNodeWithText("Close").assertIsDisplayed()
    }

    @Test fun quickMenuSettingsPersistAndHotkeyClosesDialog() {
        compose.onNodeWithContentDescription("Quick menu").performClick()
        compose.onNodeWithText("Media volume",substring=true).assertExists()
        compose.onNodeWithContentDescription("Keep screen awake").performScrollTo().performClick()
        Assert.assertEquals("true",awaitSettings {it.values["keep_awake"]=="true"}.values["keep_awake"])
        compose.onNodeWithContentDescription("Use system brightness").performScrollTo().performClick()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle {compose.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_F1));compose.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_F1))}
        compose.onNodeWithText("Close").assertExists()
        compose.runOnIdle {
            val window=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!
            window.callback.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_F1))
            window.callback.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_F1))
        }
        compose.onNodeWithText("Keep screen awake").assertDoesNotExist()
    }
    @Test fun interfaceSizeEnlargesControlsSupportsDialogControllerAndPersists() {
        fun awaitScale(value: Float) {
            compose.waitUntil(10000) {
                compose.runOnIdle {}
                val current=androidx.lifecycle.ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value
                kotlin.math.abs(org.retros.console.display.interfaceScale(current.values)-value)<.001f
            }
            val stored=runBlocking {GlobalContext.get().get<SettingsRepository>().settings.first()}
            Assert.assertEquals(value,org.retros.console.display.interfaceScale(stored.values),.001f)
        }
        fun scrollTo(label: String) {compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription(label))}
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Open Display").performClick()
        scrollTo("Output: Phone")
        val before=compose.onNodeWithContentDescription("Output: Phone").fetchSemanticsNode().boundsInRoot.height
        scrollTo("Interface size: 150%")
        compose.onNodeWithContentDescription("Interface size: 150%").performClick()
        awaitScale(1.5f)
        scrollTo("Output: Phone")
        val after=compose.onNodeWithContentDescription("Output: Phone").fetchSemanticsNode().boundsInRoot.height
        Assert.assertTrue("Whole button must grow with UI density",after>before*1.45f)
        compose.onNodeWithContentDescription("Quick menu").performClick()
        val menuSlider=hasContentDescription("UI size") and hasAnyAncestor(isDialog())
        compose.onNode(menuSlider).performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus){it()}
        compose.runOnIdle {
            val window=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!
            window.decorView.requestFocusFromTouch()
        }
        compose.onNode(menuSlider).performSemanticsAction(SemanticsActions.RequestFocus){it()}
        compose.runOnIdle {
            val window=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!
            for(action in listOf(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.ACTION_UP))
                window.callback.dispatchKeyEvent(android.view.KeyEvent(action,android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        }
        awaitScale(1.55f)
        compose.onNode(menuSlider).assertIsFocused()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        scrollTo("Interface size: 200%")
        compose.onNodeWithContentDescription("Interface size: 200%").performClick()
        awaitScale(2f)
        compose.activityRule.scenario.recreate()
        awaitScale(2f)
        scrollTo("Interface size: 100%")
        compose.onNodeWithContentDescription("Interface size: 100%").assertIsDisplayed().performClick()
        awaitScale(1f)
        scrollTo("Interface size: 75%")
        compose.onNodeWithContentDescription("Interface size: 75%").performClick()
        awaitScale(.75f)
        scrollTo("Output: Phone")
        val compact = compose.onNodeWithContentDescription("Output: Phone").fetchSemanticsNode().boundsInRoot.height
        Assert.assertTrue("Compact scale must reduce the actual layout size", compact < before * .85f)
        compose.activityRule.scenario.recreate()
        awaitScale(.75f)
    }
    @Test @Config(qualifiers="w360dp-h800dp-port-mdpi")
    fun maximumInterfacePreferenceKeepsSmallPhoneNavigationAndResetAccessible() {
        runBlocking {GlobalContext.get().get<SettingsRepository>().option(org.retros.console.display.INTERFACE_SCALE_OPTION,"2.0")}
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithContentDescription("Favourites").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Favourites").assertIsSelected().performClick()
        compose.onNodeWithContentDescription("Quick menu").performClick()
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNodeWithText("Display").performScrollTo().performClick()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Interface size: 100%"))
        compose.onNodeWithContentDescription("Interface size: 200%").assertIsSelected()
        screenshot("interface-scale-small-phone")
        compose.onNodeWithContentDescription("Interface size: 100%").performClick()
        compose.waitUntil(10000) {
            compose.runOnIdle {}
            org.retros.console.display.interfaceScale(androidx.lifecycle.ViewModelProvider(compose.activity)[AppViewModel::class.java].settings.value.values)==1f
        }
    }
    @Test fun displaySettingsOpenFromBothMenusAndKeepPreferencesAcrossRecreation() {
        compose.onNodeWithContentDescription("Quick menu").performClick()
        compose.onNodeWithText("Display").performClick()
        compose.onNodeWithContentDescription("Output: Automatic").assertExists()
        compose.runOnIdle {
            compose.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_ESCAPE))
            compose.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_ESCAPE))
        }
        compose.onNodeWithContentDescription("Home").assertIsSelected()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Open Display").performClick()
        compose.onNodeWithContentDescription("Output: Phone").performClick()
        Assert.assertEquals("phone",awaitSettings {it.values["display_output"]=="phone"}.values["display_output"])
        compose.onNodeWithContentDescription("Output: Phone").assertIsSelected()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Games follow output"))
        compose.onNodeWithContentDescription("Games follow output").performClick()
        awaitSettings {it.values["games_follow_display"]=="false"}
        compose.onNodeWithText("Android display settings").assertExists()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Orientation: Landscape"))
        compose.onNodeWithContentDescription("Orientation: Landscape").performClick()
        awaitSettings {it.values["display_orientation"]=="landscape"}
        compose.waitForIdle()
        compose.runOnIdle {Assert.assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,compose.activity.requestedOrientation)}
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Screen margins"))
        compose.onNodeWithContentDescription("Screen margins").performSemanticsAction(SemanticsActions.SetProgress) {it(8f)}
        Assert.assertEquals(8,awaitSettings {it.theme.safeArea==8}.theme.safeArea)
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Output: Phone"))
        compose.onNodeWithContentDescription("Output: Phone").assertIsSelected()
        Assert.assertEquals("false",awaitSettings {it.values["games_follow_display"]=="false"}.values["games_follow_display"])
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Games follow output"))
        compose.onNodeWithContentDescription("Games follow output").performClick()
        awaitSettings {it.values["games_follow_display"]=="true"}
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Orientation: Automatic"))
        compose.onNodeWithContentDescription("Orientation: Automatic").performClick()
        awaitSettings {it.values["display_orientation"]=="auto"}
        compose.waitForIdle()
        compose.runOnIdle {Assert.assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,compose.activity.requestedOrientation)}
        compose.onNodeWithContentDescription("Quick menu").performClick()
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNodeWithText("Display").performClick()
        // Re-entering the same page intentionally retains its scroll position.
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Output: Automatic"))
        compose.onNodeWithContentDescription("Output: Automatic").assertIsDisplayed().performClick()
        awaitSettings {it.values["display_output"]=="auto"}
        val info=compose.activity.packageManager.getActivityInfo(android.content.ComponentName(compose.activity,MainActivity::class.java),0)
        Assert.assertEquals(android.content.pm.ActivityInfo.LAUNCH_MULTIPLE,info.launchMode)
    }
    @Test fun displayControlsExposeRecoveryAndKeepUnsupportedPowerDisabled() {
        compose.onNodeWithContentDescription("Quick menu").performClick()
        compose.onNodeWithText("Display").performClick()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Phone screen: Turn phone screen off"))
        compose.onNodeWithContentDescription("Phone screen: Turn phone screen off").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Phone screen: Dim phone").assertIsNotEnabled()
        // These controls share a tall lazy item; composition alone does not
        // mean the button's touch target is inside the visible viewport.
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("Restore phone screen"))
        compose.onNodeWithText("Restore phone screen").assertIsDisplayed().performClick()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("Use phone · safe recovery"))
        compose.onNodeWithText("Use phone · safe recovery").performScrollTo().assertIsDisplayed().performClick()
        awaitSettings {it.values["display_output"]=="phone"}
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Output: Phone"))
        compose.onNodeWithContentDescription("Output: Phone").assertIsSelected()
        val provider=org.retros.console.emulator.ProviderCatalog.all.first()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("${provider.name} output: Phone"))
        compose.onNodeWithContentDescription("${provider.name} output: Phone").performClick()
        awaitSettings {it.values["emulator_output_${provider.packageName}"]=="phone"}
        compose.onNodeWithContentDescription("${provider.name} output: Follow output").performClick()
        awaitSettings {it.values["emulator_output_${provider.packageName}"]=="follow"}
    }
    @Test fun controllerMappingCanBeChangedWithButtonsAndRestored() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Open Controllers"))
        compose.onNodeWithContentDescription("Open Controllers").performClick()
        compose.onNodeWithText("Confirm · A").performClick()
        compose.onNodeWithText("B",useUnmergedTree=true).performClick()
        compose.onNodeWithText("Confirm · B").assertExists();compose.onNodeWithText("Back · A").assertExists()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("Test confirm"))
        compose.runOnIdle {compose.activity.window.decorView.requestFocusFromTouch()}
        var attempts=0
        while(compose.onAllNodes(hasText("Test confirm") and isFocused()).fetchSemanticsNodes().isEmpty() && attempts++<50)compose.onRoot().performKeyInput {pressKey(Key.Tab)}
        compose.onNodeWithText("Test confirm").assertIsFocused()
        compose.runOnIdle {
            compose.activity.dispatchKeyEvent(android.view.KeyEvent(0,android.view.KeyEvent.KEYCODE_BUTTON_B))
            compose.activity.dispatchKeyEvent(android.view.KeyEvent(1,android.view.KeyEvent.KEYCODE_BUTTON_B))
        }
        compose.onNodeWithText("Confirm presses: 1").assertExists()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("Reset frontend buttons"))
        compose.onNodeWithText("Reset frontend buttons").performClick()
        compose.onNodeWithText("Confirm · A").assertExists();compose.onNodeWithText("Back · B").assertExists()
        screenshot("controllers-tablet")
    }
    @Test fun scrapeEntryFollowsTheSelectedSystemAcrossVisits() {
        for((name,short) in listOf("Super Nintendo" to "SNES","Nintendo Entertainment System" to "NES")) {
            compose.onNodeWithContentDescription("Systems").performClick()
            compose.onNodeWithContentDescription("Browse $name games").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Scrape system").performClick()
            compose.onNodeWithText("System: $short").assertExists()
            compose.onNodeWithText("Scrape system").assertIsNotEnabled()
        }
    }
    @Test fun librarySearchAndGameDetailRoundTrip() {
        compose.onNodeWithContentDescription("Library").performClick()
        screenshot("library-tablet")
        compose.onNodeWithText("Search games").performTextInput("Lunar")
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").assertExists().performClick()
        screenshot("game-tablet")
        compose.onNodeWithText("Try demo launch").assertExists().performClick()
        compose.onNodeWithText("Demo session").assertExists()
        compose.onNodeWithText("Return to console").performClick()
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.onNodeWithText("Search games").assertExists()
        compose.onNode(hasSetTextAction()).assertTextContains("Lunar")
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").assertIsDisplayed()
    }
    @Test fun appearanceAndAccountsAreReachable() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Open Appearance").performClick()
        compose.onNodeWithText("THEME PRESETS").assertExists()
        screenshot("appearance-tablet")
        compose.onNodeWithText("Ember").performClick()
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Open Accounts"))
        compose.onNodeWithContentDescription("Open Accounts").performClick()
        screenshot("accounts-tablet")
        compose.onNodeWithContentDescription("Configure RetroAchievements").performClick()
        compose.onNodeWithText("Web API key").assertExists()
        compose.onNodeWithText("Cancel").performClick()
    }
    @Test fun mainColourPickerPersistsCustomPaletteWithoutPageIntroductions() {
        compose.onNodeWithText("Welcome home.").assertDoesNotExist()
        compose.onNodeWithText("Pick up where you left off. Or find your next adventure.").assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Make it yours.").assertDoesNotExist()
        compose.onNodeWithContentDescription("Open Appearance").performClick()
        compose.onNodeWithText("Set the atmosphere.").assertDoesNotExist()
        val wheel=compose.onNodeWithContentDescription("Main colour wheel")
        wheel.performScrollTo().performTouchInput { click(center) }
        awaitSettings { it.theme.accent=="#FFFFFF" }
        compose.onNodeWithText("Highlight").performScrollTo().performClick()
        val highlight=compose.onNodeWithContentDescription("Highlight wheel")
        highlight.performScrollTo().performTouchInput {
            click(androidx.compose.ui.geometry.Offset(centerX + width * .39f, centerY))
        }
        val saved=awaitSettings {it.theme.accent=="#FFFFFF" && it.theme.secondary=="#FF0000"}.theme
        Assert.assertEquals("Custom",saved.name)
        Assert.assertEquals(saved,ThemeSpec.parse(saved.json()))
        screenshot("appearance-colour-wheel")
        compose.onNodeWithText("Main colour hex").assertDoesNotExist()
        compose.onNodeWithText("Red").assertDoesNotExist()
        compose.onNodeWithText("Green").assertDoesNotExist()
        compose.onNodeWithText("Blue").assertDoesNotExist()
        compose.onNodeWithContentDescription("Home").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithContentDescription("Home").assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Game details").assertIsDisplayed()
        Assert.assertEquals(saved,awaitSettings {it.theme.name=="Custom"}.theme)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        screenshot("home-custom-wheel")
    }
    @Test fun gameEditDraftsStayWithTheirGameAndLibraryStateSurvives() {
        prepareFilteredList()
        openListGame("Lunar Atlas")
        compose.onNodeWithText("Display title").performScrollTo().assertTextContains("Lunar Atlas").performTextReplacement("Lunar draft")
        returnToFilteredList()
        openListGame("Neon Circuit")
        compose.onNodeWithText("Display title").performScrollTo().assertTextContains("Neon Circuit").performTextReplacement("Neon draft")
        returnToFilteredList()
        openListGame("Lunar Atlas")
        compose.onNodeWithText("Display title").performScrollTo().assertTextContains("Lunar draft")
        compose.onNodeWithText("Find artwork").performScrollTo().performClick()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Display title").performScrollTo().assertTextContains("Lunar draft")
    }
    @Test fun artworkSearchDraftsStayWithTheirGameAndLibraryStateSurvives() {
        prepareFilteredList()
        openListGame("Lunar Atlas")
        compose.onNodeWithText("Find artwork").performScrollTo().performClick()
        compose.onNodeWithText("Game title").performScrollTo().assertTextContains("Lunar Atlas").performTextReplacement("Lunar cover query")
        returnToFilteredList()
        openListGame("Neon Circuit")
        compose.onNodeWithText("Find artwork").performScrollTo().performClick()
        compose.onNodeWithText("Game title").performScrollTo().assertTextContains("Neon Circuit").performTextReplacement("Neon cover query")
        returnToFilteredList()
        openListGame("Lunar Atlas")
        compose.onNodeWithText("Find artwork").performScrollTo().performClick()
        compose.onNodeWithText("Game title").performScrollTo().assertTextContains("Lunar cover query")
    }
    private fun prepareFilteredList() {
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").performTextInput("r")
        compose.onNodeWithText("Grid").performClick()
        compose.onNodeWithText("Sort: Title").performClick()
    }
    private fun returnToFilteredList() {
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").assertTextContains("r")
        compose.onNodeWithText("List").assertExists()
        compose.onNodeWithText("Sort: Recent").assertExists()
    }
    private fun openListGame(title: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title, substring = true))
        compose.onNodeWithText(title, substring = true).performClick()
        if(compose.onAllNodesWithText("Find artwork").fetchSemanticsNodes().isEmpty()){
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Game options"))
            compose.onNodeWithText("Game options").performClick()
        }
    }
    @Test fun homeRendersAtTabletSize() {
        compose.onNodeWithText("Game details").assertIsDisplayed()
        screenshot("home-robolectric-tablet")
    }
    @Test fun optionalPcLibraryAndTransfersHaveReachableControls() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithContentDescription("Open Transfers").performScrollTo().performClick()
        compose.onNodeWithText("Choose receiving folder").assertExists()
        compose.onNodeWithText("Start receiving").assertIsNotEnabled()
        screenshot("transfers-tablet")
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Open PC & Android games"))
        compose.onNodeWithContentDescription("Open PC & Android games").performClick()
        compose.onNodeWithText("Enable PC library").assertExists()
        runBlocking {GlobalContext.get().get<SettingsRepository>().option("pc_enabled","true")}
        compose.onNodeWithText("Import Steam library").performScrollTo().assertExists()
        screenshot("pc-tablet")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Open Winlator"))
        compose.onNodeWithText("Open Winlator").assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Find installed apps"))
        compose.onNodeWithText("Find installed apps").assertExists()
    }
    @Test @Config(qualifiers="w411dp-h891dp-port-mdpi") fun phoneLayoutHasReachableNavigation() {
        compose.onNodeWithText("Game details").assertIsDisplayed()
        screenshot("home-portrait")
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").assertIsDisplayed()
        screenshot("library-portrait")
    }
    @Test @Config(qualifiers="w360dp-h792dp-port-mdpi") fun narrowPhoneLibraryStillHasTwoColumns() {
        compose.onNodeWithContentDescription("Library").performClick()
        val first=compose.onNodeWithContentDescription("Afterglow, Dreamcast").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val second=compose.onNodeWithContentDescription("Cloud Harbour, Nintendo DS").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(first.top,second.top)
        Assert.assertTrue(second.left > first.right)
    }
    @Test @Config(qualifiers="w411dp-h891dp-port-mdpi") fun libraryGridScrollsAsOnePageAndActiveTabReturnsToTop() {
        compose.onNodeWithContentDescription("Library").performClick()
        val navBounds=compose.onNodeWithContentDescription("Library").fetchSemanticsNode().boundsInRoot
        val last=hasContentDescription("Tiny Cosmos, Nintendo Entertainment System")
        compose.onNodeWithTag("Page scroll").performScrollToNode(last)
        compose.onNodeWithText("Search games").assertIsNotDisplayed()
        compose.onNodeWithText("CONSOLE  /  LIBRARY").assertIsNotDisplayed()
        Assert.assertEquals(navBounds,compose.onNodeWithContentDescription("Library").fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { compose.activity.window.decorView.requestFocusFromTouch() }
        compose.onNode(last).performSemanticsAction(SemanticsActions.RequestFocus) {it()}
        compose.onNode(last).performKeyInput {pressKey(Key.Enter)}
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.onNode(last).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("Search games").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").assertIsDisplayed()
        compose.onNodeWithText("CONSOLE  /  LIBRARY").assertIsDisplayed()
        screenshot("library-whole-page-top")
    }
    @Test @Config(qualifiers="w411dp-h640dp-port-mdpi") fun libraryListTabResetPreservesSearchAndSortAcrossTabsAndRecreation() {
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").performTextInput("o")
        compose.onNodeWithText("Grid").performClick()
        compose.onNodeWithText("Sort: Title").performClick()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("D-pad  Navigate     A / Enter  Select     B / Esc  Back"))
        compose.onNodeWithText("Search games").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").assertIsDisplayed().assertTextContains("o")
        compose.onNodeWithText("Sort: Recent").assertIsDisplayed()
        compose.onNodeWithText("List").assertIsDisplayed()
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("D-pad  Navigate     A / Enter  Select     B / Esc  Back"))
        compose.onNodeWithContentDescription("Home").performClick()
        compose.onNodeWithContentDescription("Library").performClick()
        compose.onNodeWithText("Search games").assertIsDisplayed().assertTextContains("o")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Search games").assertIsDisplayed().assertTextContains("o")
    }
    @Test @Config(qualifiers="w411dp-h891dp-port-mdpi") fun systemsCardsScrollResetAndOpenTheMatchingLibrary() {
        compose.onNodeWithContentDescription("Systems").performClick()
        compose.onNodeWithContentDescription("Browse Nintendo Entertainment System games").assertIsDisplayed()
        screenshot("systems-logos-portrait")
        compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription("Browse PlayStation Portable games"))
        compose.onNodeWithText("Widescreen portable PlayStation gaming on UMD discs.",useUnmergedTree=true).assertIsDisplayed()
        screenshot("systems-logos-playstation")
        compose.onNodeWithText("CONSOLE  /  SYSTEMS").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Systems").performClick()
        compose.onNodeWithText("CONSOLE  /  SYSTEMS").assertIsDisplayed()
        compose.onNodeWithContentDescription("Browse Super Nintendo games").performClick()
        compose.onNodeWithText("SNES ▾").assertIsDisplayed()
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").assertIsDisplayed()
    }
    @Test @Config(qualifiers="w891dp-h411dp-land-mdpi") fun shortLandscapeHomeAndSettingsScrollUnderFixedTabs() {
        for(page in listOf("Home","Settings")) {
            compose.onNodeWithContentDescription(page).performClick()
            val bounds=compose.onNodeWithContentDescription(page).fetchSemanticsNode().boundsInRoot
            compose.onNodeWithTag("Page scroll").performScrollToNode(hasText("D-pad  Navigate     A / Enter  Select     B / Esc  Back"))
            compose.onNodeWithText("CONSOLE  /  ${page.uppercase()}").assertIsNotDisplayed()
            Assert.assertEquals(bounds,compose.onNodeWithContentDescription(page).fetchSemanticsNode().boundsInRoot)
            screenshot("${page.lowercase()}-scrolled-landscape")
            compose.onNodeWithContentDescription(page).performClick()
            compose.onNodeWithText("CONSOLE  /  ${page.uppercase()}").assertIsDisplayed()
        }
    }
    @Test @Config(qualifiers="w891dp-h411dp-land-mdpi") fun shortLandscapePhoneKeepsEveryPrimaryPageReachable() {
        val pages=listOf("Home","Library","Systems","Achievements","Settings")
        pages.forEach { compose.onNodeWithContentDescription(it).assertIsDisplayed() }
        screenshot("home-phone-landscape")
        compose.runOnIdle { compose.activity.window.decorView.requestFocusFromTouch() }
        var attempts=0
        while(compose.onAllNodes(hasContentDescription("Home") and isFocused()).fetchSemanticsNodes().isEmpty() && attempts++<10) {
            compose.onRoot().performKeyInput { pressKey(Key.Tab) }
        }
        compose.onNodeWithContentDescription("Home").assertIsFocused()
        for(destination in pages.drop(1)) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNodeWithContentDescription(destination).assertIsFocused().assertIsDisplayed()
            compose.onRoot().performKeyInput { pressKey(Key.Enter) }
            compose.onNodeWithContentDescription(destination).assertIsSelected()
        }
        compose.onNodeWithContentDescription("Open Appearance").assertIsDisplayed()
        screenshot("settings-phone-landscape")
    }
    @Test @Config(qualifiers="w1280dp-h800dp-land-mdpi") fun largeTextKeepsHomeAndSettingsActionsReachable() {
        runBlocking {GlobalContext.get().get<SettingsRepository>().theme(ThemeSpec(reducedMotion=true,textScale=1.4f))}
        compose.onNodeWithText("Game details").assertIsDisplayed()
        screenshot("home-large-type")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Open PC & Android games"))
        compose.onNodeWithContentDescription("Open PC & Android games").assertIsDisplayed()
        screenshot("settings-large-type")
    }
    @Test fun keyboardCanActivateNavigationAndReturnFromDetails() {
        compose.runOnIdle { compose.activity.window.decorView.requestFocusFromTouch() }
        compose.onNodeWithContentDescription("Library").performSemanticsAction(SemanticsActions.RequestFocus) {it()}
        compose.onNodeWithContentDescription("Library").assertIsFocused()
        compose.onNodeWithContentDescription("Library").performKeyInput {pressKey(Key.Enter)}
        compose.onNodeWithText("Search games").assertExists()
        compose.onNodeWithText("Search games").performTextInput("Lunar")
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").performSemanticsAction(SemanticsActions.RequestFocus) {it()}
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").performKeyInput {pressKey(Key.Enter)}
        compose.onNodeWithText("Try demo launch").assertExists()
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.onNodeWithContentDescription("Lunar Atlas, Super Nintendo, favourite").assertIsFocused()
    }

    @Test fun directionalNavigationAndKeyboardReachSettingsActionsWithoutFocusInjection() {
        compose.runOnIdle { compose.activity.window.decorView.requestFocusFromTouch() }
        val keyboardDialogs = mutableSetOf<android.app.Dialog>()
        fun press(key: Key) {
            // A Dialog creates its own Compose root. Select the declared dialog
            // semantics, rather than relying on the unordered root collection.
            val hasDialog = compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()
            if (hasDialog) compose.runOnIdle {
                val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                if (keyboardDialogs.add(dialog)) {
                    // Robolectric initializes each new dialog in touch mode;
                    // key injection bypasses the platform input stage that exits
                    // that mode. Establish keyboard mode for this window only.
                    dialog.window!!.decorView.requestFocusFromTouch()
                    org.junit.Assert.assertFalse(dialog.window!!.decorView.isInTouchMode)
                }
            }
            val target = if (hasDialog) compose.onNode(isDialog()) else compose.onRoot()
            target.performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
        fun focusByTab(matcher: SemanticsMatcher, maximum: Int = 50) {
            var attempts = 0
            while (compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isEmpty() && attempts++ < maximum) press(Key.Tab)
            compose.onNode(matcher).assertIsFocused().assertIsDisplayed()
        }
        fun backByEscape() {
            // Exercise the Activity's Escape -> Android Back mapping as well as
            // Compose focus movement; no direct call to BackHandler or requester.
            compose.runOnIdle {
                compose.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ESCAPE))
                compose.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ESCAPE))
            }
            compose.waitForIdle()
        }
        focusByTab(hasContentDescription("Home"))
        for (destination in listOf("Library", "Systems", "Achievements", "Settings")) {
            press(Key.DirectionDown)
            compose.onNodeWithContentDescription(destination).assertIsFocused()
            press(Key.Enter)
            compose.onNodeWithContentDescription(destination).assertIsSelected()
        }
        compose.onNodeWithContentDescription("Open Appearance").assertExists()

        focusByTab(hasContentDescription("Open Appearance"))
        press(Key.Enter)
        compose.onNodeWithText("THEME PRESETS").assertExists()
        focusByTab(hasText("Ember"))
        press(Key.Enter)
        Assert.assertEquals("Ember",awaitSettings {it.theme.name=="Ember"}.theme.name)
        backByEscape()
        compose.onNodeWithContentDescription("Open Appearance").assertExists()

        focusByTab(hasContentDescription("Open Transfers"))
        press(Key.Enter)
        focusByTab(hasText("Choose receiving folder"))
        compose.onNodeWithText("Start receiving").assertIsNotEnabled()
        backByEscape()

        focusByTab(hasContentDescription("Open Accounts"))
        press(Key.Enter)
        focusByTab(hasContentDescription("Configure RetroAchievements"))
        press(Key.Enter)
        compose.onNodeWithText("Web API key").assertExists()
        focusByTab(hasText("Cancel"), 12)
        press(Key.Enter)
        compose.onNodeWithText("Web API key").assertDoesNotExist()
        backByEscape()

        focusByTab(hasContentDescription("Open PC & Android games"))
        press(Key.Enter)
        compose.onNodeWithText("Enable PC library").assertExists()
        backByEscape()
        compose.onNodeWithContentDescription("Settings").assertIsSelected()
        compose.onNodeWithContentDescription("Open PC & Android games").assertIsDisplayed()
    }
}
