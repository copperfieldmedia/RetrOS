package org.retros.console.frontend

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.ComposeActivityFixtureRule
import org.retros.console.model.Game
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class,qualifiers="w1024dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameDetailHeaderTest {
    @get:Rule(order=0)val fixture=ComposeActivityFixtureRule()
    @get:Rule(order=1)val compose=createAndroidComposeRule<ComponentActivity>()
    private val game=Game("g","Grand Theft Auto III (USA)","ps2",playCount=3,playedMillis=60000L,
        description="A game with a very long description. ".repeat(35))

    @Test fun narrowHeaderFitsLongTitleAndAllActionsAndExpandsTheDescription() {
        var plays=0
        compose.setContent {ConsoleTheme(ThemeSpec()) {Box(Modifier.width(320.dp)) {
            GameDetailHeader(game,null,"",null,false,{plays++},{},{},{})
        }}}
        compose.onNodeWithText(game.title).assertIsDisplayed()
        compose.onNodeWithText("Play game").assertIsDisplayed().performClick()
        compose.onNodeWithText("Game options").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add to favourites").assertIsDisplayed()
        compose.onNodeWithText("More").assertIsDisplayed().performClick()
        compose.onNodeWithText("Less").assertExists()
        assertEquals(1,plays)
    }

    @Test fun wideHeaderKeepsActionsBesideTheCoverAndOmitsMissingDescription() {
        compose.setContent {ConsoleTheme(ThemeSpec()) {Box(Modifier.width(840.dp)) {
            GameDetailHeader(game.copy(description=""),null,"",null,false,{},{},{},{})
        }}}
        val cover=compose.onNodeWithContentDescription("Artwork placeholder for ${game.title}").getUnclippedBoundsInRoot()
        val title=compose.onNodeWithText(game.title).getUnclippedBoundsInRoot()
        val play=compose.onNodeWithText("Play game").getUnclippedBoundsInRoot()
        assertTrue(title.left>=cover.right && play.top<cover.bottom)
        compose.onNodeWithText("More").assertDoesNotExist()
    }
}
