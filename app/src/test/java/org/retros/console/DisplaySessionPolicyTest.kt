package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.DisplaySessionPolicy
import org.retros.console.display.DisplayWindowResult

class DisplaySessionPolicyTest {
    private val own="org.retros.console"
    private val runtime="test.emulator"
    private fun event(policy: DisplaySessionPolicy,pkg: String?,now: Long=1001,
                      type: String?="android.widget.FrameLayout",full: Boolean=false,system: Boolean=false,blackout: Boolean=false,display: Int?=12)=
        policy.window(pkg,own,type,full,system,blackout,now,display)

    @Test fun restoredOrSupersededAsyncChoiceCannotRearmThePhone() {
        val policy=DisplaySessionPolicy()
        policy.restore();val old=policy.choiceToken()
        policy.restore() // User taps Restore while persistence is suspended.
        assertFalse(policy.completeChoice(old,true));assertFalse(policy.armed)
        val newer=policy.choiceToken()
        assertTrue(policy.completeChoice(newer,false));assertFalse(policy.armed)
        assertFalse(policy.completeChoice(old,true));assertFalse(policy.armed)
        policy.restore();val latest=policy.choiceToken()
        assertTrue(policy.completeChoice(latest,true));assertTrue(policy.armed)
    }

    @Test fun explicitActivationInvalidatesEarlierChoiceCompletionAndFreshProcessIsUnarmed() {
        val policy=DisplaySessionPolicy();val old=policy.choiceToken()
        policy.activate()
        assertFalse(policy.completeChoice(old,false));assertTrue(policy.armed)
        assertFalse(DisplaySessionPolicy().armed)
    }

    @Test fun pendingLaunchCannotBlackOutUntilTheExactRuntimeIsObserved() {
        val policy=DisplaySessionPolicy();policy.activate();policy.launch(runtime,12,1000)
        assertFalse(policy.readyForBlackout());assertEquals(-1,policy.currentRuntimeDisplay())
        assertEquals(DisplayWindowResult.IGNORED,event(policy,own))
        assertFalse(policy.readyForBlackout())
        assertEquals(DisplayWindowResult.RUNTIME,event(policy,runtime))
        assertTrue(policy.readyForBlackout());assertEquals(12,policy.currentRuntimeDisplay())
        assertFalse(policy.expire(20000)) // A valid active runtime has no pending-launch deadline.
    }

    @Test fun expiredMatchingWindowCannotRearmAndInvalidatesPendingPreferenceCompletion() {
        val policy=DisplaySessionPolicy();policy.activate();val choice=policy.choiceToken();policy.launch(runtime,12,1000)
        assertEquals(DisplayWindowResult.EXPIRED,event(policy,runtime,11000))
        assertFalse(policy.armed);assertNull(policy.runtimePackage);assertEquals(-1,policy.currentRuntimeDisplay())
        assertFalse(policy.completeChoice(choice,true))
        assertEquals(DisplayWindowResult.OTHER_APP,event(policy,runtime,11001))
        assertFalse(policy.armed);assertFalse(policy.runtimeObserved)
    }

    @Test fun runtimeObservedOnPhoneCannotBlackOutEvenWhenExternalLaunchWasRequested() {
        val policy=DisplaySessionPolicy();policy.activate();policy.launch(runtime,12,1000)
        assertEquals(-1,policy.runtimeDisplay)
        assertEquals(DisplayWindowResult.RUNTIME,event(policy,runtime,display=0))
        assertTrue(policy.runtimeObserved);assertEquals(0,policy.currentRuntimeDisplay())
        assertFalse(policy.readyForBlackout())
    }

    @Test fun unknownRuntimeDisplayStaysOnAndLosingItsObservationRevokesBlackout() {
        val policy=DisplaySessionPolicy();policy.activate();policy.launch(runtime,12,1000)
        for(unknown in listOf(null,-1)) {
            event(policy,runtime,display=unknown)
            assertEquals(-1,policy.currentRuntimeDisplay());assertFalse(policy.readyForBlackout())
        }
        event(policy,runtime,display=12)
        assertTrue(policy.readyForBlackout())
        event(policy,runtime,display=null)
        assertFalse(policy.readyForBlackout());assertEquals(-1,policy.currentRuntimeDisplay())
    }

    @Test fun actualExternalDisplayOverridesRequestedDisplayWithoutInventingPlacement() {
        val policy=DisplaySessionPolicy();policy.activate();policy.launch(runtime,12,1000)
        event(policy,runtime,display=7)
        assertEquals(12,policy.requestedRuntimeDisplay)
        assertEquals(7,policy.currentRuntimeDisplay());assertTrue(policy.readyForBlackout())
        // A later runtime window on the phone immediately stops blackout eligibility.
        event(policy,runtime,1002,display=0)
        assertEquals(0,policy.currentRuntimeDisplay());assertFalse(policy.readyForBlackout())
    }

    @Test fun onlyVerifiedNonFullscreenOemOverlayPreservesAnActiveSession() {
        fun active()=DisplaySessionPolicy().also {it.activate();it.launch(runtime,12,1000);event(it,runtime)}
        val allowed=active()
        assertEquals(DisplayWindowResult.IGNORED,event(allowed,"com.oplus.games",system=true))
        assertTrue(allowed.armed);assertTrue(allowed.runtimeObserved)
        for((type,full,system) in listOf(Triple("android.widget.FrameLayout",true,true),Triple("android.widget.FrameLayout",false,false),Triple("com.oplus.games.MainActivity",false,true))) {
            val policy=active()
            assertEquals(DisplayWindowResult.OTHER_APP,event(policy,"com.oplus.games",type=type,full=full,system=system))
            assertFalse(policy.armed);assertNull(policy.runtimePackage)
        }
        val idle=DisplaySessionPolicy();idle.activate()
        assertEquals(DisplayWindowResult.OTHER_APP,event(idle,"com.oplus.games",system=true))
        assertFalse(idle.armed)
    }

    @Test fun overlaysCannotExtendAnExpiredLaunchOrHideAnUnrelatedAppSwitch() {
        val expired=DisplaySessionPolicy();expired.activate();expired.launch(runtime,12,1000)
        assertEquals(DisplayWindowResult.EXPIRED,event(expired,"com.oplus.games",11000,system=true))
        assertFalse(expired.armed)
        val pending=DisplaySessionPolicy();pending.activate();pending.launch(runtime,12,1000)
        assertEquals(DisplayWindowResult.OTHER_APP,event(pending,"test.browser",1001))
        assertFalse(pending.armed);assertNull(pending.runtimePackage)
        assertEquals(DisplayWindowResult.OTHER_APP,event(pending,runtime,1002))
    }

    @Test fun phoneSidebarCannotWakeAnExternalSessionButSimilarWindowsStillRestore() {
        fun active()=DisplaySessionPolicy().also {it.activate();it.launch(runtime,12,1000);event(it,runtime)}
        val allowed=active()
        assertEquals(DisplayWindowResult.IGNORED,event(allowed,"com.coloros.smartsidebar",type="android.view.ViewGroup",system=true,display=0))
        assertTrue(allowed.armed);assertEquals(12,allowed.currentRuntimeDisplay())
        event(allowed,own)
        assertEquals(DisplayWindowResult.IGNORED,event(allowed,"com.coloros.smartsidebar",type="android.view.ViewGroup",system=true,display=0,blackout=true))
        assertTrue(allowed.armed)
        for(display in listOf(null,12)) {
            val policy=active()
            assertEquals(DisplayWindowResult.OTHER_APP,event(policy,"com.coloros.smartsidebar",type="android.view.ViewGroup",system=true,display=display))
            assertFalse(policy.armed)
        }
        for((type,full,system) in listOf(Triple("android.view.ViewGroup",true,true),Triple("android.view.ViewGroup",false,false),Triple("SidebarActivity",false,true))) {
            val policy=active()
            assertEquals(DisplayWindowResult.OTHER_APP,event(policy,"com.coloros.smartsidebar",type=type,full=full,system=system,display=0))
            assertFalse(policy.armed)
        }
        val expired=DisplaySessionPolicy();expired.activate();expired.launch(runtime,12,1000)
        assertEquals(DisplayWindowResult.EXPIRED,event(expired,"com.coloros.smartsidebar",11000,type="android.view.ViewGroup",system=true,display=0))
        assertFalse(expired.armed)
    }

    @Test fun onlyTheOwnedActiveBlackoutWindowIsIgnoredWhileFrontendReturnClearsRuntime() {
        val policy=DisplaySessionPolicy();policy.activate();policy.launch(runtime,12,1000);event(policy,runtime)
        assertEquals(DisplayWindowResult.IGNORED,event(policy,own,type="org.retros.console.display.PhoneBlackoutView",blackout=true))
        assertTrue(policy.runtimeObserved)
        assertEquals(DisplayWindowResult.FRONTEND,event(policy,own,type="org.retros.console.MainActivity",blackout=true))
        assertNull(policy.runtimePackage)
        // Consent may continue for the visible external frontend, but no foreign runtime is armed.
        assertTrue(policy.armed);assertEquals(-1,policy.currentRuntimeDisplay())
        policy.launch(runtime,12,2000);event(policy,runtime,2001)
        assertEquals(DisplayWindowResult.FRONTEND,event(policy,own,2002,type="org.retros.console.display.PhoneBlackoutView",blackout=false))
        assertNull(policy.runtimePackage)
    }
}
