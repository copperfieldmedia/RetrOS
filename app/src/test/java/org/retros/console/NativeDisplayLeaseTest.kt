package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.NativeDisplayLease
import org.retros.console.display.NativeDisplayObservation

class NativeDisplayLeaseTest {
    private val first="11111111-1111-1111-1111-111111111111"
    private val second="22222222-2222-2222-2222-222222222222"
    @Test fun launchRequestAndUnknownOrPhonePlacementNeverProveExternalGameplay() {
        val lease=NativeDisplayLease();lease.begin(first,0)
        assertEquals(-1,lease.currentDisplay())
        lease.report(first,-1,true,1);assertEquals(-1,lease.currentDisplay())
        lease.report(first,0,true,2);assertEquals(0,lease.currentDisplay())
        lease.report(first,9,true,3);assertEquals(9,lease.currentDisplay())
        lease.report(first,9,false,4);assertEquals(-1,lease.currentDisplay())
    }
    @Test fun supersededProcessCannotClearNewSessionOrExtendItsDeadline() {
        val lease=NativeDisplayLease();lease.begin(first,0);lease.report(first,7,true,2)
        lease.begin(second,10)
        assertFalse(lease.end(first));assertFalse(lease.report(first,7,true,5000))
        assertEquals(second,lease.token);assertEquals(-1,lease.currentDisplay())
        assertFalse(lease.expired(10009));assertTrue(lease.expired(10010))
        assertFalse(lease.report(second,9,true,11000)) // A late report cannot resurrect an expired lease.
        assertTrue(lease.end(second));assertNull(lease.token)
    }
    @Test fun staleOutOfOrderAndFutureReportsCannotRenewVisibility() {
        val lease=NativeDisplayLease();lease.begin(first,0)
        assertTrue(lease.report(first,9,true,1000,900,2))
        assertFalse(lease.report(first,0,false,1100,800,1))
        assertFalse(lease.report(first,9,true,3500,1000,3))
        assertFalse(lease.report(first,9,true,3500,3501,4))
        assertTrue(lease.expired(4900))
        assertFalse(lease.report(first,9,true,5000,5000,5))
        lease.end(first)
        assertFalse(lease.begin(first,5100,1))
        assertTrue(lease.begin(second,5100,2))
    }
    @Test fun pendingLaunchKeepOldAndDelayedSwitchPreserveTheActualActivityOwner() {
        val lease=NativeDisplayLease();assertTrue(lease.prepare(first,0,1))
        lease.report(first,7,true,1000)
        assertFalse(lease.prepare(second,1500,2))
        assertFalse(lease.end(second)) // Cancelling a pending selection retains the running game.
        for(time in 2000L..30000L step 1000)assertTrue(lease.report(first,7,true,time))
        assertEquals(first,lease.token);assertEquals(7,lease.currentDisplay())
        assertTrue(lease.begin(second,31000,2)) // The new Activity finally adopts its request.
        assertFalse(lease.end(first));assertFalse(lease.report(first,7,true,31001))
        assertTrue(lease.report(second,9,true,31002));assertEquals(9,lease.currentDisplay())
    }
    @Test fun lateActualVisibilityRecoversColdLaunchAfterTimeoutWithoutExtendingTheGracePeriod() {
        val lease=NativeDisplayLease();assertTrue(lease.prepare(first,0,1))
        assertFalse(lease.expire(9999));assertTrue(lease.expire(10000))
        assertNull(lease.token);assertEquals(-1,lease.currentDisplay())
        assertFalse(lease.report(first,3,true,21883,21883,1))
        assertEquals(NativeDisplayObservation.RECOVERED,lease.observe(first,1,3,true,21883,21883,1))
        assertEquals(first,lease.token);assertEquals(3,lease.currentDisplay())
        assertFalse(lease.expire(25882));assertTrue(lease.expire(25883))
        assertEquals(-1,lease.currentDisplay())
    }
    @Test fun aFreshLiveSessionMayRecoverAfterLongSuspendWithoutRetainingDisplayEvidence() {
        val lease=NativeDisplayLease();lease.begin(first,0,1)
        lease.report(first,7,true,1000,1000,7)
        assertTrue(lease.expire(5000));assertEquals(-1,lease.currentDisplay())
        val resume=3_600_000L
        assertFalse(lease.expire(resume));assertNull(lease.token)
        assertEquals(NativeDisplayObservation.RECOVERED,lease.observe(first,1,9,true,resume,resume,8))
        assertEquals(9,lease.currentDisplay())
    }
    @Test fun staleFutureOutOfOrderInvisibleAndUnknownReportsCannotRecoverCandidate() {
        val lease=NativeDisplayLease();lease.begin(first,0,1)
        lease.report(first,7,true,1000,1000,7);lease.expire(5000)
        val rejected=listOf(
            lease.observe(first,1,9,true,8000,5999,8),
            lease.observe(first,1,9,true,8000,8001,8),
            lease.observe(first,1,9,true,8000,-1,8),
            lease.observe(first,1,9,true,8000,8000,7),
            lease.observe(first,1,9,true,8000,8000,-1),
            lease.observe(first,1,9,false,8000,8000,8),
            lease.observe(first,1,-1,true,8000,8000,8),
            lease.observe(second,1,9,true,8000,8000,8)
        )
        assertTrue(rejected.all {it==NativeDisplayObservation.REJECTED})
        assertNull(lease.token);assertEquals(-1,lease.currentDisplay())
        assertEquals(NativeDisplayObservation.REJECTED,lease.observe(first,1,9,true,8000,8000,8))
        assertEquals(NativeDisplayObservation.RECOVERED,lease.observe(first,1,9,true,8000,8000,9))
    }
    @Test fun explicitEndAndActuallyAdoptedNewGenerationInvalidateExpiredCandidate() {
        val ended=NativeDisplayLease();ended.begin(first,0,1);ended.expire(10000)
        assertTrue(ended.end(first))
        assertEquals(NativeDisplayObservation.REJECTED,ended.observe(first,1,3,true,22000,22000,1))
        val superseded=NativeDisplayLease();superseded.begin(first,0,1);superseded.expire(10000)
        assertEquals(NativeDisplayObservation.ADOPTED,superseded.observe(second,2,9,true,22000,22000,1))
        assertFalse(superseded.end(first))
        assertEquals(NativeDisplayObservation.REJECTED,superseded.observe(first,1,3,true,22001,22001,99))
        assertEquals(second,superseded.token);assertEquals(9,superseded.currentDisplay())
    }
    @Test fun cancellingPendingSwitchAfterTimeoutPreservesTheOldActualOwner() {
        val lease=NativeDisplayLease();lease.prepare(first,0,1);lease.report(first,7,true,1000,1000,1)
        assertTrue(lease.expire(5000))
        assertFalse(lease.prepare(second,10000,2));assertFalse(lease.end(second))
        assertNull(lease.token);assertEquals(-1,lease.currentDisplay())
        assertEquals(NativeDisplayObservation.RECOVERED,lease.observe(first,1,7,true,30000,30000,2))
        assertFalse(lease.prepare(second,31000,2))
        assertEquals(NativeDisplayObservation.REJECTED,lease.observe(second,2,9,false,31000,31000,3))
        assertEquals(first,lease.token)
        assertEquals(NativeDisplayObservation.ADOPTED,lease.observe(second,2,9,true,32000,32000,4))
        assertEquals(NativeDisplayObservation.REJECTED,lease.observe(first,1,7,true,32001,32001,5))
    }
}
