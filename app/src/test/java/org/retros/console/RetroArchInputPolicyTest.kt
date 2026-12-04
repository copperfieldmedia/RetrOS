package org.retros.console

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.input.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=android.app.Application::class,shadows=[ControllerAccessibilityInfoShadow::class])
class RetroArchInputPolicyTest {
    @Test fun automaticQuirkIsNarrowAndBothOverridesWork() {
        assertTrue(RetroArchInputPolicy.nativeExit("auto","OPPO","CPH2025",33))
        assertTrue(RetroArchInputPolicy.nativeExit("auto","oppo","cph2025",33))
        for(device in listOf(Triple("Other","CPH2025",33),Triple("OPPO","Other",33),Triple("OPPO","CPH2025",34))) {
            assertFalse(RetroArchInputPolicy.nativeExit("auto",device.first,device.second,device.third))
            assertTrue(RetroArchInputPolicy.nativeExit("native",device.first,device.second,device.third))
        }
        assertFalse(RetroArchInputPolicy.nativeExit("service","OPPO","CPH2025",33))
        for(pkg in listOf("com.retroarch","com.retroarch.aarch64","com.retroarch.ra32")) {
            assertFalse(RetroArchInputPolicy.filterKeys(true,true,pkg,true))
            assertTrue(RetroArchInputPolicy.filterKeys(true,true,pkg,false))
        }
        assertTrue(RetroArchInputPolicy.filterKeys(true,true,"other.emulator",true))
        assertFalse(RetroArchInputPolicy.filterKeys(false,true,"other.emulator",false))
        assertFalse(RetroArchInputPolicy.filterKeys(true,false,"other.emulator",false))
    }

    @Test fun nativeSessionRetainsWindowObservationWithoutKeyFilteringAndRestoresOnlyForArmedServiceSession() {
        val activityController=Robolectric.buildActivity(Activity::class.java).setup()
        val activity=activityController.get()
        val controller=Robolectric.buildService(ReturnToFrontendService::class.java).create()
        val service=controller.get()
        val flag=AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        ControllerBindings.config.value=ControllerConfig(returnEnabled=true,retroArchReturn="native")
        service.serviceInfo=AccessibilityServiceInfo().apply {flags=flag or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS}
        ReturnToFrontendService::class.java.getDeclaredMethod("onServiceConnected").apply {isAccessible=true}.invoke(service)
        fun filtering()=(service.serviceInfo?.flags ?: 0) and flag!=0
        fun window(pkg: String)=service.onAccessibilityEvent(AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {packageName=pkg})
        try {
            assertFalse(filtering());assertTrue(ReturnSession.connected.value)
            assertTrue(service.serviceInfo.flags and AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS!=0)
            ReturnSession.launch(activity,Intent().setComponent(ComponentName("com.retroarch","com.retroarch.Player")))
            assertFalse(filtering())
            window("com.retroarch");assertTrue(ReturnSession.active());assertFalse(filtering())
            window("com.retroarch");assertFalse(filtering())
            window("another.app");assertFalse(ReturnSession.active());assertFalse(filtering())
            window("com.retroarch");assertFalse(filtering())
            ReturnSession.launch(activity,Intent().setComponent(ComponentName("other.emulator","other.emulator.Player")))
            assertFalse(filtering())
            window("other.emulator");assertTrue(filtering())
            ControllerBindings.save(ControllerBindings.config.value.copy(returnEnabled=false));assertFalse(filtering())
            ControllerBindings.save(ControllerBindings.config.value.copy(returnEnabled=true));assertTrue(filtering())
            ReturnSession.clear();assertFalse(filtering())
        }finally {
            controller.destroy();activityController.pause().stop().destroy()
            ControllerBindings.config.value=ControllerConfig();ReturnSession.clear()
        }
    }
}

/** Robolectric has no connected accessibility-system Binder; model its info round trip only. */
@org.robolectric.annotation.Implements(android.accessibilityservice.AccessibilityService::class)
class ControllerAccessibilityInfoShadow: org.robolectric.shadows.ShadowAccessibilityService() {
    private var currentFlags=0
    @org.robolectric.annotation.Implementation
    fun getServiceInfo(): AccessibilityServiceInfo=AccessibilityServiceInfo().apply {flags=currentFlags}
    @org.robolectric.annotation.Implementation
    fun setServiceInfo(info: AccessibilityServiceInfo) {currentFlags=info.flags}
}
