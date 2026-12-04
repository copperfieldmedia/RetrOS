package org.retros.console

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.frontend.GuideScreen
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FreshFrontendTest {
    @get:Rule(order = 0) val fixture = ComposeActivityFixtureRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun firstVisitOffersSetupAndStorageActionsOnAPortraitTouchscreen() {
        val actions = mutableListOf<String>()
        compose.setContent {
            ConsoleTheme(ThemeSpec(reducedMotion = true)) {
                GuideScreen(true, 0, { actions += "step $it" }, { actions += "finish" }, {}, {},
                    { actions += "create" }, { actions += "folder" }, { actions += "sample" })
            }
        }
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(frame))
            val file = File("../artifacts/screenshots/polish-onboarding.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for (label in listOf("Explore sample library", "Next", "Create ROM library", "Choose game folder", "Skip setup")) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performTouchInput { click(center) }
        }
        compose.runOnIdle { assertEquals(listOf("sample", "step 1", "create", "folder", "finish"), actions) }
    }
}
