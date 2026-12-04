package org.retros.console.startup

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class ConsoleStartupTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    @Test @Config(sdk=[26]) fun olderDevicesUsePublicHomeSettings() {
        assertEquals(Settings.ACTION_HOME_SETTINGS,ConsoleLauncher.requestIntent(context).action)
    }
    @Test fun homeRoleIsRecheckedAfterCancellationGrantAndRemoval() {
        val role=context.getSystemService(android.app.role.RoleManager::class.java)
        val shadow=shadowOf(role)
        shadow.addAvailableRole(android.app.role.RoleManager.ROLE_HOME)
        assertFalse(ConsoleLauncher.isDefault(context))
        assertEquals("android.app.role.action.REQUEST_ROLE",ConsoleLauncher.requestIntent(context).action)
        assertFalse(ConsoleLauncher.isDefault(context)) // Merely opening/cancelling does not claim success.
        shadow.addHeldRole(android.app.role.RoleManager.ROLE_HOME)
        assertTrue(ConsoleLauncher.isDefault(context))
        assertEquals(Settings.ACTION_HOME_SETTINGS,ConsoleLauncher.requestIntent(context).action)
        shadow.removeHeldRole(android.app.role.RoleManager.ROLE_HOME)
        org.robolectric.shadows.ShadowRoleManager.addRoleHolder(android.app.role.RoleManager.ROLE_HOME,"com.example.launcher",android.os.Process.myUserHandle())
        assertFalse(ConsoleLauncher.isDefault(context))
    }
    @Test fun alternateHomeIsExplicitAndCannotReopenSelf() {
        val component=ComponentName("com.example.launcher","com.example.launcher.Home")
        val intent=ConsoleLauncher.alternateIntent(component,context.packageName)
        assertEquals(component,intent.component)
        assertTrue(intent.hasCategory(Intent.CATEGORY_HOME))
        assertEquals(0,intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
        assertThrows(IllegalArgumentException::class.java) {ConsoleLauncher.alternateIntent(ComponentName(context.packageName,"MainActivity"),context.packageName)}
    }
    @Test fun startupNeverAcceptsLockedOrUnrequestedWork() {
        assertFalse(StartupNotification.eligible(Intent.ACTION_BOOT_COMPLETED,false,true))
        assertFalse(StartupNotification.eligible(Intent.ACTION_BOOT_COMPLETED,true,false))
        assertFalse(StartupNotification.eligible(Intent.ACTION_USER_UNLOCKED,true,true))
        assertFalse(StartupNotification.eligible("arbitrary",true,true))
        assertTrue(StartupNotification.eligible(Intent.ACTION_BOOT_COMPLETED,true,true))
        assertTrue(StartupNotification.eligible(Intent.ACTION_MY_PACKAGE_REPLACED,true,true))
    }
    @Test fun bootOptOutDoesNotLaunchAnything() {
        StartupNotification.setEnabled(context,false)
        StartupReceiver().onReceive(context,Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(shadowOf(context as Application).nextStartedActivity)
        assertNull(shadowOf(context as Application).nextStartedService)
        assertEquals(0,context.getSystemService(NotificationManager::class.java).activeNotifications.size)
    }
    @Test fun notificationOffersExplicitRecoveryWithoutLaunchingIt() {
        StartupNotification.post(context)
        val notifications=context.getSystemService(NotificationManager::class.java).activeNotifications
        assertEquals(1,notifications.size)
        val notification=notifications.single().notification
        val open=shadowOf(notification.contentIntent).savedIntent
        assertEquals("org.retros.console.MainActivity",open.component?.className)
        val recovery=shadowOf(notification.actions.single().actionIntent).savedIntent
        assertEquals(RecoveryActivity::class.java.name,recovery.component?.className)
        assertNotEquals(0,recovery.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP)
        assertEquals(0,recovery.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
        assertNull(shadowOf(context as Application).nextStartedActivity)
        assertNull(shadowOf(context as Application).nextStartedService)
    }
    @Test fun deniedNotificationsStillLeaveStartupOptInAndRecoveryAvailable() {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        StartupNotification.setEnabled(context,true)
        StartupNotification.post(context)
        assertTrue(StartupNotification.enabled(context))
        assertFalse(StartupNotification.available(context))
        assertEquals(0,context.getSystemService(NotificationManager::class.java).activeNotifications.size)
        Robolectric.buildActivity(RecoveryActivity::class.java).setup().use {assertNotNull(it.get().findViewById<View>(android.R.id.content))}
    }
    @Test fun recoveryWorksWithoutKoinDatabaseOrFrontendSettings() {
        Robolectric.buildActivity(RecoveryActivity::class.java).setup().use {controller ->
            val activity=controller.get()
            fun buttons(view: View): List<Button> = if(view is Button)listOf(view) else if(view is ViewGroup)(0 until view.childCount).flatMap {buttons(view.getChildAt(it))} else emptyList()
            val controls=buttons(activity.findViewById(android.R.id.content))
            assertTrue(controls.any {it.text=="Retry RetrOS"})
            controls.single {it.text=="Android settings"}.performClick()
            assertEquals(Settings.ACTION_SETTINGS,shadowOf(activity).nextStartedActivity.action)
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BUTTON_B))
            assertFalse(activity.isFinishing)
        }
    }
    @Test fun homeGatewayDoesNotAutoForwardWhenReturningFromSettings() {
        Robolectric.buildActivity(HomeEntryActivity::class.java,ConsoleLauncher.homeIntent()).setup().use {controller ->
            val activity=controller.get()
            val first=shadowOf(activity).nextStartedActivity
            assertEquals("org.retros.console.MainActivity",first.component?.className)
            assertTrue(first.getBooleanExtra("retros.home",false))
            assertEquals(0,first.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
            controller.pause().stop().restart().start().resume()
            assertNull(shadowOf(activity).nextStartedActivity)
            controller.newIntent(ConsoleLauncher.homeIntent())
            assertEquals("org.retros.console.MainActivity",shadowOf(activity).nextStartedActivity.component?.className)
        }
    }
    @Test fun preparingHomeForAnExternalGameDoesNotCoverTheNewGame() {
        val prepare=ConsoleLauncher.homeIntent().putExtra("retros.prepare_home",true)
        Robolectric.buildActivity(HomeEntryActivity::class.java,prepare).setup().use {controller ->
            assertNull(shadowOf(controller.get()).nextStartedActivity)
            assertFalse(controller.get().intent.hasExtra("retros.prepare_home"))
            controller.newIntent(ConsoleLauncher.homeIntent())
            assertTrue(shadowOf(controller.get()).nextStartedActivity.getBooleanExtra("retros.home",false))
        }
    }
    @Test fun homeAndRecoveryAreIsolatedFromMovableFrontend() {
        val pm=context.packageManager
        val home=pm.getActivityInfo(ComponentName(context,HomeEntryActivity::class.java),0)
        val recovery=pm.getActivityInfo(ComponentName(context,RecoveryActivity::class.java),0)
        val main=pm.getActivityInfo(ComponentName(context,org.retros.console.MainActivity::class.java),0)
        assertTrue(home.exported)
        assertFalse(recovery.exported)
        assertEquals(context.packageName+":recovery",home.processName)
        assertEquals(home.processName,recovery.processName)
        assertNotEquals(home.taskAffinity,main.taskAffinity)
        assertEquals(android.content.pm.ActivityInfo.LAUNCH_MULTIPLE,main.launchMode)
    }
    @Test fun startupCrashLoopExpiresAndDoesNotCountLaterDeaths() {
        assertFalse(StartupGuard.mustRecover(1,1000,2000))
        assertTrue(StartupGuard.mustRecover(2,1000,2000))
        assertFalse(StartupGuard.mustRecover(2,1000,122000))
        assertFalse(StartupGuard.mustRecover(2,2000,1000))
    }
    @Test fun serviceHealthSeparatesDisabledBindingAndFailure() {
        assertEquals("Off",org.retros.console.frontend.returnServiceStatus(false,false,false))
        assertEquals("Connecting…",org.retros.console.frontend.returnServiceStatus(true,false,true))
        assertTrue(org.retros.console.frontend.returnServiceStatus(true,false,false).contains("not connected"))
        assertEquals("Connected",org.retros.console.frontend.returnServiceStatus(true,true,false))
    }
}
