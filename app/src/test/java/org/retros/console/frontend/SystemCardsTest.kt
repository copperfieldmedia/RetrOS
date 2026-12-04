package org.retros.console.frontend

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.model.Game
import org.retros.console.model.Systems
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class,qualifiers="w960dp-h640dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class SystemCardsTest {
    @get:Rule(order=0) val fixture=org.retros.console.ComposeActivityFixtureRule()
    @get:Rule(order=1) val compose=createAndroidComposeRule<ComponentActivity>()

    @Test fun entirePopulatedCatalogueCanBeBrowsedIncludingSwitch() {
        var selected=""
        val games=Systems.all.map {Game(it.id,it.name,it.id)}
        compose.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {SystemsScreen(games,{}) {selected=it}}}
        for(system in Systems.all) {
            val label="Browse ${system.name} games"
            compose.onNodeWithTag("Page scroll").performScrollToNode(hasContentDescription(label))
            compose.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
            assertEquals(system.id,selected)
        }
        assertNotNull(systemIdentity("switch").logo)
        assertTrue(systemIdentity("future-console").info.isNotBlank())
    }
}
