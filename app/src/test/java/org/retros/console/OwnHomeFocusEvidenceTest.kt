package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.NativeControllerFocusPolicy
import org.retros.console.display.NativeControllerHomeEvidence
import org.retros.console.display.OwnHomeFocusEvidence

class OwnHomeFocusEvidenceTest {
    @Test fun onlyFreshUninterruptedOwnHomeFocusCanReplaceAccessibilityEvidence() {
        val home=OwnHomeFocusEvidence()
        val recovery=NativeControllerHomeEvidence()
        assertFalse(home.focused(10000))
        assertTrue(home.observe(true,10100,10100,1,10200,true))
        recovery.event(true,10100,10200)
        assertTrue(home.focused(10800))
        assertFalse("Missing heartbeat must fail closed",home.focused(11201))
        assertTrue(home.observe(true,10100,30000,2,30100,false))
        assertTrue(home.focused(30650))
        assertTrue(recovery.authorize(NativeControllerFocusPolicy.Request(8,10000,10100,30000),30650))
        assertTrue("A touch, deliberate leave or focus loss revokes eligibility",home.observe(false,10100,30700,3,30700,false))
        assertFalse(home.focused(30700))
        assertFalse("Older queued messages cannot restore it",home.observe(true,10100,30701,2,30702,false))
        assertFalse(home.focused(30702))
    }
    @Test fun delayedFutureAndDeadHomeReportsNeverAuthorizeRecovery() {
        val home=OwnHomeFocusEvidence()
        assertFalse(home.observe(true,100,100,1,601,true))
        assertFalse(home.observe(true,800,800,2,700,true))
        assertFalse(home.observe(true,900,800,3,800,true))
        assertTrue(home.observe(true,1000,1000,4,1000,true))
        home.clear()
        assertFalse(home.focused(1001))
        assertTrue("A recreated Home has its own sequence",home.observe(true,1100,1100,1,1100,true))
    }
}
