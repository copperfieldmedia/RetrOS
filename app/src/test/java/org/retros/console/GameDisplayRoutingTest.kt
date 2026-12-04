package org.retros.console

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.Display
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.display.DisplayRouting
import org.retros.console.display.DisplayLaunchException
import org.retros.console.emulator.LaunchContracts
import org.retros.console.emulator.ProviderCatalog
import org.retros.console.input.ReturnSession
import org.retros.console.input.ControllerBindings
import org.retros.console.input.ControllerConfig
import org.retros.console.model.Game
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.android.internal.DisplayConfig
import java.util.function.Consumer

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class GameDisplayRoutingTest {
    private val controller=Robolectric.buildActivity(Activity::class.java).setup()
    private val activity get()=controller.get()
    private val added=mutableListOf<Int>()
    @Before fun prepare() {
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS,true)
        ControlledActivityManager.allowed=null;ControlledActivityManager.requestedDisplays.clear()
    }
    @After fun cleanup() {ReturnSession.clear();ReturnSession.connected.value=false;ControllerBindings.config.value=ControllerConfig();added.forEach {ShadowDisplayManager.removeDisplay(it)};controller.pause().stop().destroy()}
    private fun output(name: String,flags: Int=Display.FLAG_PRESENTATION): Int {
        val id=ShadowDisplayManager.addDisplay("w1280dp-h800dp",name)
        // Presentation discovery checks both flags and the HDMI display type.
        ReflectionHelpers.callStaticMethod<Unit>(ShadowDisplayManager::class.java,"changeDisplay",
            ClassParameter.from(Int::class.javaPrimitiveType!!,id),ClassParameter.from(Consumer::class.java,Consumer<DisplayConfig> {it.flags=flags;it.type=2}))
        added+=id
        return id
    }
    private fun options(bundle: Bundle)=ReflectionHelpers.callStaticMethod<ActivityOptions>(ActivityOptions::class.java,"fromBundle",ClassParameter.from(Bundle::class.java,bundle))
    private fun target(settings: Map<String,String> = emptyMap())=options(DisplayRouting.gameOptions(activity,Intent(),settings)!!).launchDisplayId

    @Test fun automaticPhoneAndNamedOutputsMatchTheFrontendSelection() {
        val tv=output("TV");val monitor=output("Monitor")
        assertEquals(tv,target())
        assertEquals(0,target(mapOf("display_output" to "phone")))
        assertEquals(monitor,target(mapOf("display_output" to "external:Monitor")))
    }
    @Test fun reconnectUsesTheNewDisplayIdAndUsesTheConnectedScreenWhileTheNamedScreenIsAway() {
        val old=output("TV");val other=output("Other")
        ShadowDisplayManager.removeDisplay(old);added.remove(old)
        assertEquals(other,target(mapOf("display_output" to "external:TV")))
        val replacement=output("TV")
        assertEquals(replacement,target(mapOf("display_output" to "external:TV")))
    }
    @Test fun homeAndGameExitResolveLiveDisplaysAndKeepTheTvTaskSeparate() {
        val dock=org.retros.console.display.ConsoleDock
        val tv=output("TV")
        dock.remember(activity,"external:TV")
        assertEquals(tv,dock.target(activity))
        val phone=dock.frontendIntent(activity,0).component!!
        val external=dock.frontendIntent(activity,tv).component!!
        assertEquals(MainActivity::class.java.name,phone.className)
        assertEquals(HdmiConsoleActivity::class.java.name,external.className)
        val pm=activity.packageManager
        val tvInfo=pm.getActivityInfo(external,0)
        assertFalse(tvInfo.exported)
        assertNotEquals(pm.getActivityInfo(phone,0).taskAffinity,tvInfo.taskAffinity)
        dock.remember(activity,"phone")
        assertEquals(0,dock.target(activity))
        dock.remember(activity,"auto")
    }
    @Test fun privateDisplaysAreExcludedAndAnUnsupportedDeviceKeepsPhoneOutput() {
        output("Private",Display.FLAG_PRESENTATION or Display.FLAG_PRIVATE)
        assertEquals(0,target())
        output("TV")
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS,false)
        assertEquals(0,target())
    }
    @Test fun optingOutLeavesDisplayChoiceToAndroidAndTheRuntime() {
        output("TV")
        assertNull(DisplayRouting.gameOptions(activity,Intent(),mapOf("games_follow_display" to "false")))
    }
    @Test fun everyEmulatorDispatchKeepsItsExistingContractAndDocumentReadGrant() {
        val tv=output("TV")
        for(provider in ProviderCatalog.all) {
            val game=Game("fixture","Fixture",if(provider.id.startsWith("retroarch")) "nes" else provider.systems.first(),uri="content://com.android.externalstorage.documents/document/primary%3ARoms%2FFixture.nes")
            val intent=LaunchContracts.intent(provider,game,emptyMap(),"/data/user/0/${provider.packageName}","/data/app/fixture/base.apk")
            val before=intent.toUri(0)
            ReturnSession.launch(activity,intent,mapOf("display_output" to "external:TV"))
            val launched=shadowOf(activity).nextStartedActivityForResult
            assertEquals(tv,options(launched.options).launchDisplayId)
            assertEquals(before,launched.intent.toUri(0))
            assertEquals(Uri.parse(game.uri),launched.intent.clipData!!.getItemAt(0).uri)
            assertTrue(launched.intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
            assertFalse(launched.intent.hasExtra("layoutInDisplayCutoutMode"))
        }
    }

    @Test @Config(sdk=[35],shadows=[ControlledActivityManager::class])
    fun refusedExternalDisplayNeverDispatchesAndClearsThePreviousReturnSession() {
        val tv=output("TV")
        val intent=Intent().setComponent(ComponentName("test.emulator","test.emulator.Player"))
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
        // Establish a real armed fixture first; the denied launch must invalidate it.
        ReturnSession.launch(activity,intent,mapOf("games_follow_display" to "false"))
        ReturnSession.window("test.emulator",activity.packageName)
        assertTrue(ReturnSession.active());assertNotNull(shadowOf(activity).nextStartedActivity)
        ControlledActivityManager.allowed=true
        assertEquals(tv,target())
        ControlledActivityManager.allowed=false
        val failure=assertThrows(DisplayLaunchException::class.java) {ReturnSession.launch(activity,intent)}
        assertTrue(failure.message!!.contains("selected display"));assertNull(failure.cause)
        assertEquals(listOf(tv,tv),ControlledActivityManager.requestedDisplays)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertNull(ReturnSession.target);assertFalse(ReturnSession.active())
        ReturnSession.window("test.emulator",activity.packageName)
        assertFalse(ReturnSession.active())
    }

    @Test @Config(sdk=[35],shadows=[ControlledActivityManager::class])
    fun routedDispatchRefusalPreservesCauseClearsArmingAndDoesNotRetry() {
        val tv=output("TV");ControlledActivityManager.allowed=true
        val failingController=Robolectric.buildActivity(RefusingActivity::class.java).setup()
        try {
            val failing=failingController.get()
            ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
            val intent=Intent().setComponent(ComponentName("test.emulator","test.emulator.Player"))
            val failure=assertThrows(DisplayLaunchException::class.java) {ReturnSession.launch(failing,intent)}
            assertSame(failing.refusal,failure.cause)
            assertTrue(failure.message!!.contains("selected output"));assertTrue(failure.message!!.contains("permission"))
            assertEquals(1,failing.calls);assertEquals(tv,options(failing.receivedOptions!!).launchDisplayId)
            assertEquals("test.emulator",failing.armedDuringDispatch)
            assertEquals(listOf(tv),ControlledActivityManager.requestedDisplays)
            assertNull(ReturnSession.target);assertFalse(ReturnSession.active())
            ReturnSession.window("test.emulator",failing.packageName)
            assertFalse(ReturnSession.active())
        } finally {failingController.pause().stop().destroy()}
    }

    @Test @Config(sdk=[35],shadows=[ControlledActivityManager::class])
    fun optedOutDispatchRefusalKeepsOriginalPermissionErrorAndDoesNotRetry() {
        output("TV") // An external display exists, but neither policy nor options should be used.
        val failingController=Robolectric.buildActivity(RefusingActivity::class.java).setup()
        try {
            val failing=failingController.get()
            ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
            val intent=Intent().setComponent(ComponentName("test.emulator","test.emulator.Player"))
            val failure=assertThrows(SecurityException::class.java) {ReturnSession.launch(failing,intent,mapOf("games_follow_display" to "false"))}
            assertSame(failing.refusal,failure);assertEquals(1,failing.calls);assertNull(failing.receivedOptions)
            assertEquals("test.emulator",failing.armedDuringDispatch)
            assertTrue(ControlledActivityManager.requestedDisplays.isEmpty())
            assertNull(ReturnSession.target);assertFalse(ReturnSession.active())
        } finally {failingController.pause().stop().destroy()}
    }

    class RefusingActivity: Activity() {
        val refusal=SecurityException("Controlled dispatch refusal")
        var calls=0
        var receivedOptions: Bundle?=null
        var armedDuringDispatch: String?=null
        override fun startActivity(intent: Intent,options: Bundle?) {
            calls++;receivedOptions=options;armedDuringDispatch=ReturnSession.target
            throw refusal
        }
    }

    @Implements(ActivityManager::class)
    class ControlledActivityManager: ShadowActivityManager() {
        companion object {
            var allowed: Boolean?=null
            val requestedDisplays=mutableListOf<Int>()
        }
        @Implementation(minSdk=29)
        protected fun isActivityStartAllowedOnDisplay(context: Context,displayId: Int,intent: Intent): Boolean {
            requestedDisplays+=displayId
            return checkNotNull(allowed) {"The display policy outcome must be set explicitly by the test."}
        }
    }
}
