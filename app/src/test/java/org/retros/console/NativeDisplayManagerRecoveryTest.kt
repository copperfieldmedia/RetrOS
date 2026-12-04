package org.retros.console

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.SettingsRepository
import org.retros.console.display.ExternalDisplayManager
import org.retros.console.display.NativeControllerFocusPolicy
import org.retros.console.display.NativeControllerHomeEvidence
import org.retros.console.display.PanelPowerBackend
import org.retros.console.display.PanelPowerResult
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeDisplayManagerRecoveryTest {
    private val token="11111111-1111-1111-1111-111111111111"
    private val dispatcher=StandardTestDispatcher()
    private lateinit var repository: SettingsRepository
    private lateinit var manager: ExternalDisplayManager
    private val panelCalls=CopyOnWriteArrayList<Int?>()
    private val discoveredOutputs=mutableListOf<org.retros.console.display.DisplayOutput>()
    private var nextOutputId=1

    @Before fun prepare() {
        Dispatchers.setMain(dispatcher)
        val context=ApplicationProvider.getApplicationContext<Context>()
        repository=SettingsRepository(context)
        manager=ExternalDisplayManager(context,repository,object: PanelPowerBackend {
            override fun exchange(externalDisplay: Int?): PanelPowerResult {
                panelCalls+=externalDisplay
                return PanelPowerResult(true,externalDisplay!=null)
            }
            override fun close()=Unit
        },discoverOutputs={discoveredOutputs.toList()})
    }

    @After fun cleanup() {
        // The production manager is application-owned; cancel its process-lifetime workers here.
        val field=ExternalDisplayManager::class.java.getDeclaredField("scope").apply {isAccessible=true}
        (field.get(manager) as CoroutineScope).cancel()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun publicOutput(name: String): Int {
        // Model the trusted output-discovery boundary. Real public/private/category discovery
        // remains covered by GameDisplayRoutingTest and the actual display integration tests.
        val id=nextOutputId++
        discoveredOutputs+=org.retros.console.display.DisplayOutput(id,name)
        return id
    }

    @Test fun initialUnfocusedHomeCreationDoesNotRevokeTheControllerDisconnectEpisode() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(10000))
        val disconnected=SystemClock.uptimeMillis()
        assertTrue(manager.ownHomeFocus(false,0,disconnected,1,true))
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        val lost=SystemClock.uptimeMillis()
        assertTrue(manager.ownHomeFocus(true,lost,lost,2,false))
        ShadowSystemClock.advanceBy(Duration.ofMillis(1000))
        val connected=SystemClock.uptimeMillis()
        ShadowSystemClock.advanceBy(Duration.ofMillis(650))
        val now=SystemClock.uptimeMillis()
        assertTrue(manager.ownHomeFocus(true,lost,now,3,false))
        val field=ExternalDisplayManager::class.java.getDeclaredField("nativeControllerHome").apply {isAccessible=true}
        val evidence=field.get(manager) as NativeControllerHomeEvidence
        assertTrue(evidence.authorize(NativeControllerFocusPolicy.Request(8,disconnected,lost,connected),now))
        val revision=evidence.revision
        assertTrue(manager.ownHomeFocus(false,lost,now,4,false))
        assertTrue("Touch/leave after focus revokes in-flight recovery",evidence.revision>revision)
    }

    private fun focusedPhoneTask(): android.app.ActivityManager.RecentTaskInfo {
        val context=ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(true)
        shadowOf(context.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(false)
        val info=android.app.ActivityManager.RecentTaskInfo().apply {
            taskId=527;topActivity=android.content.ComponentName(context,org.retros.console.emulation.runtime.NativeGameActivity::class.java)
        }
        val task=ShadowAppTask.newInstance()
        shadowOf(task).setTaskInfo(info)
        shadowOf(context.getSystemService(android.app.ActivityManager::class.java)).setAppTasks(listOf(task))
        manager.nativeBegin(token,1)
        assertTrue(manager.nativeObserve(token,1,0,true,SystemClock.elapsedRealtime(),1))
        assertTrue("The test phone must be interactive",context.getSystemService(android.os.PowerManager::class.java).isInteractive)
        assertFalse("The test phone must be unlocked",context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
        assertTrue("The discovery fixture must contain an output",discoveredOutputs.isNotEmpty())
        assertEquals("The task fixture must retain the exact native Activity",info.topActivity,context.getSystemService(android.app.ActivityManager::class.java).appTasks.single().taskInfo.topActivity)
        assertEquals(527,context.getSystemService(android.app.ActivityManager::class.java).appTasks.single().taskInfo.taskId)
        assertTrue(manager.diagnostic().contains("nativeDisplay=0"))
        return info
    }

    @Test fun nativeReattachmentReadsCurrentOutputPreferenceAndPackageOptOutWithoutAccessibility() {
        val tv=publicOutput("TV")
        focusedPhoneTask()
        val context=ApplicationProvider.getApplicationContext<Context>()
        val field=ExternalDisplayManager::class.java.getDeclaredField("settings").apply {isAccessible=true}
        for((values,expected) in listOf(
            emptyMap<String,String>() to tv,
            mapOf("display_output" to "phone") to 0,
            mapOf("games_follow_display" to "false") to 0,
            mapOf("emulator_output_${context.packageName}" to "system") to 0,
            mapOf("emulator_output_${context.packageName}" to "phone") to 0,
            mapOf("games_follow_display" to "false","emulator_output_${context.packageName}" to "external") to tv,
            mapOf("display_output" to "external:Missing") to tv)) {
            field.set(manager,org.retros.console.data.Settings(values=values))
            assertEquals(values.toString(),expected,manager.nativeReattachmentTarget(token,527,SystemClock.uptimeMillis()))
        }
        assertFalse(manager.state.value.controlsReady)
    }

    @Test fun nativeReattachmentRejectsOtherTasksInvisibleOrExpiredSessionsAndLock() {
        publicOutput("TV")
        val info=focusedPhoneTask()
        val now=SystemClock.uptimeMillis()
        assertEquals(0,manager.nativeReattachmentTarget("22222222-2222-2222-2222-222222222222",527,now))
        assertEquals(0,manager.nativeReattachmentTarget(token,528,now))
        assertEquals(0,manager.nativeReattachmentTarget(token,527,now+1))
        val original=info.topActivity
        info.topActivity=android.content.ComponentName("com.android.settings","com.android.settings.Settings")
        assertEquals(0,manager.nativeReattachmentTarget(token,527,now))
        info.topActivity=original
        val context=ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(true)
        assertEquals(0,manager.nativeReattachmentTarget(token,527,now))
        shadowOf(context.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(false)
        assertTrue(manager.nativeObserve(token,1,0,false,SystemClock.elapsedRealtime(),2))
        assertEquals(0,manager.nativeReattachmentTarget(token,527,now))
        assertTrue(manager.nativeObserve(token,1,0,true,SystemClock.elapsedRealtime(),3))
        ShadowSystemClock.advanceBy(Duration.ofMillis(4001))
        assertEquals(0,manager.nativeReattachmentTarget(token,527,SystemClock.uptimeMillis()))
    }

    @Test fun homeEntryReturnsOnlyAnExistingLiveNativeTaskAndNeverResumesItsEngine() {
        publicOutput("TV")
        val info=focusedPhoneTask()
        assertTrue(manager.returnNativeFromHome())
        val original=info.topActivity
        info.topActivity=android.content.ComponentName("com.android.settings","com.android.settings.Settings")
        assertFalse(manager.returnNativeFromHome())
        info.topActivity=original
        manager.nativeEnd(token)
        assertFalse(manager.returnNativeFromHome())
    }

    @Test fun nativeReattachmentEnumeratesReplacementHdmiIdInsteadOfReusingRemovedId() {
        val original=publicOutput("MPI107")
        focusedPhoneTask()
        assertEquals(original,manager.nativeReattachmentTarget(token,527,SystemClock.uptimeMillis()))
        discoveredOutputs.removeAll {it.id==original}
        val replacement=publicOutput("HDMI Screen")
        assertNotEquals(original,replacement)
        assertEquals(replacement,manager.nativeReattachmentTarget(token,527,SystemClock.uptimeMillis()))
    }

    private fun timeout() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(10000))
        val now=SystemClock.elapsedRealtime()
        // An invalid incoming report still has to expire and restore an overdue active lease first.
        assertFalse(manager.nativeObserve(token,1,3,true,now-2001,1))
        assertFalse(manager.nativeOwns(token))
        assertFalse(manager.state.value.armed)
        assertEquals("on",manager.state.value.phoneActive)
    }

    private fun controllerEvidence()=ExternalDisplayManager::class.java.getDeclaredField("nativeControllerHome").apply {isAccessible=true}.get(manager) as NativeControllerHomeEvidence

    @Test fun ownPhoneSettingsAndDialogsInvalidateNativeReconnectEvidence() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(10000))
        val now=SystemClock.uptimeMillis()
        val request=NativeControllerFocusPolicy.Request(4,now-100,now,now+1000)
        val evidence=controllerEvidence()
        evidence.event(true,now,now)
        for(window in listOf(MainActivity::class.java.name,"android.app.Dialog")) {
            manager.foregroundWindow("org.retros.console",window,fullScreen=true,displayId=0,eventTime=now)
            assertFalse(evidence.authorize(request,now+1650))
        }
    }

    @Test fun nativeExternalPausePaneDoesNotEraseMatchingHomeEvidence() {
        ShadowSystemClock.advanceBy(Duration.ofMillis(10000))
        val now=SystemClock.uptimeMillis()
        val request=NativeControllerFocusPolicy.Request(4,now-100,now,now+1000)
        val evidence=controllerEvidence()
        evidence.event(true,now,now)
        manager.foregroundWindow("org.retros.console",org.retros.console.emulation.runtime.NativeGameActivity::class.java.name,fullScreen=true,displayId=4,eventTime=now)
        assertTrue(evidence.authorize(request,now+1650))
    }

    @Test fun timedOutLaunchAndLateRecoveryBothDisarmAndKeepPhoneOn() {
        manager.nativeBegin(token,1)
        manager.activatePhoneMode()
        assertTrue(manager.state.value.armed)
        timeout()
        // Even a new arm action during the evidence gap must not turn late recovery into consent.
        manager.activatePhoneMode()
        assertTrue(manager.state.value.armed)
        ShadowSystemClock.advanceBy(Duration.ofMillis(11883))
        assertTrue(manager.nativeObserve(token,1,3,true,SystemClock.elapsedRealtime(),2))
        assertTrue(manager.nativeOwns(token))
        assertTrue(manager.diagnostic().contains("nativeDisplay=3"))
        assertFalse(manager.state.value.armed)
        assertEquals("on",manager.state.value.phoneActive)
        dispatcher.scheduler.runCurrent()
        assertTrue(panelCalls.none {it!=null})
    }

    @Test fun phoneModeWriteStartedBeforeTimeoutCannotRearmOnDelayedCompletion() = runBlocking {
        val editing=CountDownLatch(1)
        val releaseEdit=CountDownLatch(1)
        val blockedWrite=async(Dispatchers.IO) {
            repository.updateOption("native-display-fixture-barrier") {
                editing.countDown()
                check(releaseEdit.await(10,TimeUnit.SECONDS)) {"Timed out holding settings write"}
                "done"
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) {editing.await(10,TimeUnit.SECONDS)})
            manager.nativeBegin(token,1)
            manager.choosePhoneMode("fixture","off")
            // Run through the consent-generation check into the real queued DataStore write.
            dispatcher.scheduler.runCurrent()
            val choiceField=ExternalDisplayManager::class.java.getDeclaredField("phoneChoiceMutex").apply {isAccessible=true}
            val choice=choiceField.get(manager) as kotlinx.coroutines.sync.Mutex
            assertTrue("The pre-timeout choice must actually be waiting on its write",choice.isLocked)
            timeout()
            assertTrue(manager.nativeObserve(token,1,3,true,SystemClock.elapsedRealtime(),2))
            releaseEdit.countDown()
            blockedWrite.await()
            // DataStore resumes the queued update transform on its requesting Main dispatcher.
            // Pump that dispatcher through actual completion before awaiting the persisted flow.
            withTimeout(10000) {while(choice.isLocked){dispatcher.scheduler.runCurrent();delay(1)}}
            withTimeout(10000) {repository.settings.first {it.values["phone_screen_fixture"]=="off"}}
            dispatcher.scheduler.runCurrent()
            assertFalse(manager.state.value.armed)
            assertEquals("on",manager.state.value.phoneActive)
            assertTrue(manager.diagnostic().contains("nativeDisplay=3"))
            assertTrue(panelCalls.none {it!=null})
        } finally {releaseEdit.countDown()}
    }
}
