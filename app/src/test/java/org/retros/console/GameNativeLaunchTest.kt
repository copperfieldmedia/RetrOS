package org.retros.console

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.LaunchResult
import org.retros.console.execution.ExternalContracts
import org.retros.console.execution.GameLaunchRequest
import org.retros.console.execution.GameNativeExecutionProvider
import org.retros.console.model.Game
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/** Package-manager fixtures verify access checks, not actual GameNative gameplay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], manifest=Config.NONE, application=android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GameNativeLaunchTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val component = ComponentName("app.gamenative", "app.gamenative.MainActivity")
    private val game = Game("steam:123", "Synthetic title", "pc", uri="steam://rungameid/123", root="steam:fixture")
    private lateinit var controller: ActivityController<Activity>
    private lateinit var originalAbis: Array<String>

    @Before fun prepare() {
        originalAbis = Build.SUPPORTED_ABIS.clone()
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        Dispatchers.setMain(UnconfinedTestDispatcher())
        controller = Robolectric.buildActivity(Activity::class.java).setup()
    }

    @After fun cleanup() {
        controller.pause().stop().destroy()
        Dispatchers.resetMain()
        ShadowBuild.setSupportedAbis(originalAbis)
    }

    private fun installRuntime(gameAction: Boolean, defaultCategory: Boolean=true, exported: Boolean=true) {
        val app = ApplicationInfo().apply { packageName=component.packageName; enabled=true }
        val activity = ActivityInfo().apply {
            packageName=component.packageName; name=component.className
            applicationInfo=app; enabled=true; this.exported=exported
        }
        val info = PackageInfo().apply {
            packageName=component.packageName; versionName="fixture-version"
            applicationInfo=app
        }
        val shadow = Shadows.shadowOf(context.packageManager)
        shadow.installPackage(info)
        // installPackage stores metadata but does not populate the shadow's intent-filter map.
        // Register the component separately before attaching its real IntentFilter fixtures.
        shadow.addOrUpdateActivity(activity)
        shadow.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        if(gameAction) shadow.addIntentFilterForActivity(component, IntentFilter("app.gamenative.LAUNCH_GAME").apply {
            if(defaultCategory) addCategory(Intent.CATEGORY_DEFAULT)
        })
    }

    private fun launch() = runBlocking {
        GameNativeExecutionProvider().launch(controller.get(), GameLaunchRequest(game, mapOf("pc_enabled" to "true")))
    }

    @Test fun exportedLegacyLauncherWithoutGameActionIsNotAValidDirectLaunch() {
        installRuntime(gameAction=false)
        // The old explicit-component check succeeds for this fixture, despite no game handler.
        assertNotNull(context.packageManager.resolveActivity(ExternalContracts.gameNative("123"), 0))
        assertNotNull(context.packageManager.getLaunchIntentForPackage(component.packageName))
        assertTrue(launch() is LaunchResult.Failure)
        assertNull(Shadows.shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun actionWithoutDefaultCategoryCannotBeLaunchedAsAnExternalActivity() {
        installRuntime(gameAction=true, defaultCategory=false)
        val query = Intent("app.gamenative.LAUNCH_GAME").setPackage(component.packageName)
        assertTrue(context.packageManager.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY).isEmpty())
        assertTrue(launch() is LaunchResult.Failure)
        assertNull(Shadows.shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun nonExportedMatchingHandlerCannotBeInvokedByTheFrontend() {
        installRuntime(gameAction=true, exported=false)
        assertTrue(launch() is LaunchResult.Failure)
        assertNull(Shadows.shadowOf(controller.get()).nextStartedActivity)
    }

    @Test fun exportedDefaultHandlerReceivesOnlyTheTypedGameContract() {
        installRuntime(gameAction=true)
        val query = Intent("app.gamenative.LAUNCH_GAME").setPackage(component.packageName)
        assertTrue(context.packageManager.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY).any {
            it.activityInfo.name==component.className && it.activityInfo.exported
        })
        assertTrue(launch() is LaunchResult.Dispatched)
        val sent = requireNotNull(Shadows.shadowOf(controller.get()).nextStartedActivity) { "Expected a dispatched GameNative Intent" }
        assertEquals(component, sent.component)
        assertEquals("app.gamenative.LAUNCH_GAME", sent.action)
        assertEquals(123, sent.getIntExtra("app_id", -1))
        assertEquals("STEAM", sent.getStringExtra("game_source"))
        assertFalse(sent.hasExtra("exec_args"))
        assertFalse(sent.hasExtra("container_config"))
        assertFalse(sent.hasExtra("password"))
    }
}
