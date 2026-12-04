package org.retros.console

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.ComponentName
import android.view.KeyEvent
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.input.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class ControllerReturnTest {
    @After fun reset() {ReturnSession.clear();ReturnSession.connected.value=false;ControllerBindings.capture=null;ControllerBindings.config.value=ControllerConfig()}
    @Test fun bindingSwapsConflictingActionAndMapsBothEdges() {
        ControllerBindings.config.value=ControllerConfig();ControllerBindings.bind(0,97)
        assertEquals(97,ControllerBindings.config.value.confirm);assertEquals(96,ControllerBindings.config.value.back)
        for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP)) {
            assertEquals(KeyEvent.KEYCODE_DPAD_CENTER,consoleKeyEvent(KeyEvent(action,97))!!.keyCode)
            assertEquals(KeyEvent.KEYCODE_BACK,consoleKeyEvent(KeyEvent(action,96))!!.keyCode)
        }
        assertEquals(KeyEvent.KEYCODE_BACK,consoleKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ESCAPE))!!.keyCode)
    }
    @Test fun exactLaunchedPackageArmsAndOtherAppsDisarm() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
        ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))
        assertFalse(ReturnSession.active());assertEquals("test.emulator",ReturnSession.target)
        ReturnSession.window(activity.packageName,activity.packageName);assertEquals("test.emulator",ReturnSession.target)
        ReturnSession.window("test.emulator",activity.packageName);assertTrue(ReturnSession.active())
        ReturnSession.window("test.browser",activity.packageName);assertFalse(ReturnSession.active());assertNull(ReturnSession.target)
        ReturnSession.window("test.emulator",activity.packageName);assertFalse(ReturnSession.active())
        controller.pause().stop().destroy()
    }
    @Test fun disabledOrDisconnectedServiceNeverArms() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get();val intent=Intent().setComponent(ComponentName("test.emulator","test.emulator.Player"))
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=false;ReturnSession.launch(activity,intent);assertNull(ReturnSession.target)
        ControllerBindings.config.value=ControllerConfig(returnEnabled=false);ReturnSession.connected.value=true;ReturnSession.launch(activity,intent);assertNull(ReturnSession.target)
        controller.pause().stop().destroy()
    }
    @Test fun onlyVerifiedNonFullscreenOppoGameOverlayKeepsSessionArmed() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
        fun launch() {ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))}
        launch()
        ReturnSession.window("com.oplus.games",activity.packageName,"android.widget.FrameLayout",false,true)
        assertEquals("test.emulator",ReturnSession.target);assertFalse(ReturnSession.active())
        ReturnSession.window("test.emulator",activity.packageName);assertTrue(ReturnSession.active())
        ReturnSession.window("com.oplus.games",activity.packageName,"android.widget.FrameLayout",false,true);assertTrue(ReturnSession.active())
        ReturnSession.window("com.oplus.games",activity.packageName,"android.widget.FrameLayout",true,true);assertNull(ReturnSession.target)
        launch();ReturnSession.window("com.oplus.games",activity.packageName,"android.widget.FrameLayout",false,false);assertNull(ReturnSession.target)
        launch();ReturnSession.window("other.app",activity.packageName,"android.widget.FrameLayout",false,true);assertNull(ReturnSession.target)
        launch();ReturnSession.window("com.oplus.games",activity.packageName,"other.Window",false,true);assertNull(ReturnSession.target)
        ReturnSession.clear();ReturnSession.window("com.oplus.games",activity.packageName,"android.widget.FrameLayout",false,true);assertNull(ReturnSession.target)
        launch();org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(11))
        ReturnSession.window("com.oplus.games",activity.packageName,"android.widget.FrameLayout",false,true);assertNull(ReturnSession.target)
        controller.pause().stop().destroy()
    }
    @Test fun expiredLaunchCannotBeArmedByLateWindowEvent() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
        ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(11))
        ReturnSession.window("test.emulator",activity.packageName);assertFalse(ReturnSession.active());assertNull(ReturnSession.target)
        controller.pause().stop().destroy()
    }

    @Test fun phoneSidebarPreservesReturnButItsActivitiesAndOtherDisplaysDoNot() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true);ReturnSession.connected.value=true
        fun launch() {
            ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))
            ReturnSession.window("test.emulator",activity.packageName)
        }
        launch()
        ReturnSession.window("com.coloros.smartsidebar",activity.packageName,"android.view.ViewGroup",false,true,0)
        assertTrue(ReturnSession.active())
        for(display in listOf(null,12)) {
            launch();ReturnSession.window("com.coloros.smartsidebar",activity.packageName,"android.view.ViewGroup",false,true,display)
            assertFalse(ReturnSession.active())
        }
        launch();ReturnSession.window("com.coloros.smartsidebar",activity.packageName,"SidebarActivity",false,true,0)
        assertFalse(ReturnSession.active())
        launch();ReturnSession.window("com.coloros.smartsidebar",activity.packageName,"android.view.ViewGroup",false,false,0)
        assertFalse(ReturnSession.active())
        controller.pause().stop().destroy()
    }
    @Test fun captureOnlySeesControllerButtonsAndCanBeCancelled() {
        var calls=0;ControllerBindings.capture={calls++}
        assertFalse(ControllerBindings.captureEvent(KeyEvent(0,KeyEvent.KEYCODE_A)))
        assertTrue(ControllerBindings.captureEvent(KeyEvent(0,KeyEvent.KEYCODE_BUTTON_A)));assertEquals(1,calls)
        for(code in KeyEvent.KEYCODE_BUTTON_1..KeyEvent.KEYCODE_BUTTON_16) {
            assertTrue(ControllerBindings.captureEvent(KeyEvent(0,code)))
            assertEquals("Button ${code-KeyEvent.KEYCODE_BUTTON_1+1}",ControllerBindings.label(code))
        }
        ControllerBindings.capture=null;assertFalse(ControllerBindings.captureEvent(KeyEvent(1,KeyEvent.KEYCODE_BUTTON_A)))
    }
    @Test fun serviceObservesBothEdgesAndReturnsOnlyAfterHeldCombo() {
        val activityController=Robolectric.buildActivity(Activity::class.java).setup();val activity=activityController.get()
        val serviceController=Robolectric.buildService(ReturnToFrontendService::class.java).create();val service=serviceController.get()
        ReturnToFrontendService::class.java.getDeclaredMethod("onServiceConnected").apply {isAccessible=true}.invoke(service)
        val key=ReturnToFrontendService::class.java.getDeclaredMethod("onKeyEvent",KeyEvent::class.java).apply {isAccessible=true}
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true,holdMs=1200)
        ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))
        org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        service.onAccessibilityEvent(android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {packageName="test.emulator"})
        assertEquals(false,key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,108)))
        assertEquals(false,key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,109)))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        // Gameplay button edges and unrelated hotplug must not restart/cancel the deadline.
        assertEquals(false,key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,96)))
        service.onInputDeviceAdded(42);service.onInputDeviceChanged(42);service.onInputDeviceRemoved(42)
        // An emulator's native pause window must not cancel an already held combo.
        service.onAccessibilityEvent(android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {packageName="test.emulator"})
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(599))
        assertEquals(false,key.invoke(service,KeyEvent(KeyEvent.ACTION_UP,96)))
        assertNull(org.robolectric.Shadows.shadowOf(service).nextStartedActivity)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1))
        val returned=org.robolectric.Shadows.shadowOf(service).nextStartedActivity
        assertEquals(MainActivity::class.java.name,returned.component?.className)
        // Returning must preserve runtimes that launched above Main in the same task.
        assertNotEquals(0,returned.flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        assertNotEquals(0,returned.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
        assertEquals(0,returned.flags and (Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertFalse(ReturnSession.active())
        assertEquals(false,key.invoke(service,KeyEvent(KeyEvent.ACTION_UP,109)))
        assertEquals(false,key.invoke(service,KeyEvent(KeyEvent.ACTION_UP,108)))
        ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))
        org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        service.onAccessibilityEvent(android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {packageName="test.emulator"})
        key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,108));key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,109))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        service.onAccessibilityEvent(android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {packageName="other.app"})
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800))
        assertNull(org.robolectric.Shadows.shadowOf(service).nextStartedActivity);assertFalse(ReturnSession.active())
        for(cancel in listOf<()->Unit>({service.onInputDeviceRemoved(KeyEvent(KeyEvent.ACTION_DOWN,108).deviceId)},
            {ControllerBindings.save(ControllerBindings.config.value.copy(combo=setOf(106,107)))})) {
            ControllerBindings.save(ControllerConfig(returnEnabled=true,holdMs=1200))
            ReturnSession.launch(activity,Intent().setComponent(ComponentName("test.emulator","test.emulator.Player")))
            org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
            ReturnSession.window("test.emulator",activity.packageName)
            key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,108));key.invoke(service,KeyEvent(KeyEvent.ACTION_DOWN,109))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
            cancel()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800))
            assertNull(org.robolectric.Shadows.shadowOf(service).nextStartedActivity)
        }
        serviceController.destroy();activityController.pause().stop().destroy()
    }
}
