package org.retros.console.emulation.runtime

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.ComposeActivityFixtureRule
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AchievementCapsuleTest {
    @get:Rule(order=0) val fixture=ComposeActivityFixtureRule()
    @get:Rule(order=1) val compose=createAndroidComposeRule<ComponentActivity>()

    @Test fun pauseDefersTheQueueAndCapsulesShowDescriptionAndExpireWithoutTakingFocus() {
        val notices=AchievementNotices()
        val playing=mutableStateOf(true)
        notices.offer(AchievementNotice.Connected(1,"Race",2,9))
        notices.offer(AchievementNotice.Unlock(3,"Photo finish","Win the race by less than half a second.","",5))
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {
            Box(Modifier.width(280.dp)){if(playing.value)AchievementCapsule(notices)}
        }}
        compose.onNodeWithText("RetroAchievements connected",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithText("2/9 earned · Softcore",useUnmergedTree=true).assertIsDisplayed()
        compose.runOnIdle {playing.value=false}
        compose.onNodeWithText("RetroAchievements connected",useUnmergedTree=true).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(15000)
        org.junit.Assert.assertTrue(notices.head.value is AchievementNotice.Connected)
        compose.runOnIdle {playing.value=true}
        compose.onNodeWithText("RetroAchievements connected",useUnmergedTree=true).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(4300)
        compose.onNodeWithText("Achievement unlocked · 5 pts",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithText("Win the race by less than half a second.",useUnmergedTree=true).assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.mainClock.advanceTimeBy(15000)
        compose.onNodeWithText("Photo finish",useUnmergedTree=true).assertDoesNotExist()
    }
}
