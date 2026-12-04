package org.retros.console.frontend

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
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
@Config(sdk=[35],application=Application::class,qualifiers="w1024dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardLayoutTest {
    @get:Rule(order=0)val fixture=ComposeActivityFixtureRule()
    @get:Rule(order=1)val compose=createAndroidComposeRule<ComponentActivity>()
    private val entries=listOf("First","Second","Third","Fourth","Fifth")
    private fun render(width:Int) {
        compose.setContent {ConsoleTheme(ThemeSpec()) {Box(Modifier.width(width.dp)) {
            AdaptiveCardRows(entries,180.dp,8.dp,keyOf={it}) {title->
                SettingTile(title,if(title=="Second")"This card has a much longer description. ".repeat(3) else "Short.",Icons.Outlined.Tune){}
            }
        }}}
    }
    private fun bounds(title:String)=compose.onNodeWithContentDescription("Open $title").getUnclippedBoundsInRoot()
    @Test fun mixedHeightCardsLineUpAndTheFinalPairUsesTheRow() {
        render(660)
        val first=bounds("First");val second=bounds("Second");val third=bounds("Third")
        val fourth=bounds("Fourth");val fifth=bounds("Fifth")
        assertEquals(first.top,second.top);assertEquals(first.bottom,second.bottom);assertEquals(first.bottom,third.bottom)
        assertEquals(fourth.top,fifth.top);assertEquals(fourth.bottom,fifth.bottom)
        assertEquals(first.left,fourth.left);assertEquals(third.right,fifth.right)
        assertTrue(fourth.right-fourth.left>first.right-first.left)
        assertEquals(8f,(fourth.top-first.bottom).value,1f)
    }
    @Test fun singleColumnKeepsNaturalHeights() {
        render(290)
        val first=bounds("First");val second=bounds("Second")
        assertTrue(second.bottom-second.top>first.bottom-first.top)
        assertEquals(first.left,second.left)
        assertEquals(8f,(second.top-first.bottom).value,1f)
    }
}
