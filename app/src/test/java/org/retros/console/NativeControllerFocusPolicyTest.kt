package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.NativeControllerFocusPolicy
import org.retros.console.display.NativeControllerHomeEvidence
import org.retros.console.display.NativeControllerFocusCommit

class NativeControllerFocusPolicyTest {
    private fun episode(lossBeforeRemoval: Boolean=false)=NativeControllerFocusPolicy().apply {
        focus(true,4,9000)
        if(lossBeforeRemoval)focus(false,4,9900)
        disconnected(4,10000,true)
        if(!lossBeforeRemoval)focus(false,4,10100)
        connected(30000)
    }
    private fun request()=requireNotNull(episode().attempt(4,30650,true))

    @Test fun disconnectAndReconnectUseObservedExternalFocusWithoutResumingAnything() {
        for(before in listOf(false,true)) {
            val policy=episode(before)
            val request=policy.attempt(4,30650,true)
            assertNotNull(request)
            assertEquals(4,request!!.display)
            assertEquals(10000L,request.disconnectedAt)
            assertNull("One reconnect cannot repeatedly reclaim focus",policy.attempt(4,30651,true))
        }
    }
    @Test fun lossAtReconnectIsAlsoCorrelatedButAnUnrelatedLossIsNot() {
        fun policy(loss: Long)=NativeControllerFocusPolicy().apply {
            focus(true,4,9000);disconnected(4,10000,true);focus(false,4,loss);connected(30000)
        }
        assertNotNull(policy(30100).attempt(4,30750,true))
        assertNull(policy(20000).attempt(4,30750,true))
        val alreadyElsewhere=NativeControllerFocusPolicy().apply {
            focus(true,4,1000);focus(false,4,2000);disconnected(4,10000,true);connected(30000)
        }
        assertNull(alreadyElsewhere.attempt(4,30650,true))
    }
    @Test fun noPhysicalDisconnectOrExternalFocusCannotAuthorizeRecovery() {
        val fresh=NativeControllerFocusPolicy().apply {connected(30000)}
        assertNull(fresh.attempt(4,30650,true))
        for(display in listOf(-1,0)) {
            val phone=NativeControllerFocusPolicy().apply {focus(true,display,9000);disconnected(display,10000,true);focus(false,display,10100);connected(30000)}
            assertNull(phone.attempt(display,30650,true))
        }
    }
    @Test fun lifecycleUserLeaveAndDialogsCancelPendingReconnect() {
        val policy=episode()
        policy.cancel()
        policy.connected(31000)
        assertNull(policy.attempt(4,31650,true))
        assertNull(episode().attempt(4,30650,false))
        assertNull(episode().attempt(5,30650,true))
        val regained=episode().apply {focus(true,4,30100)}
        assertNull(regained.attempt(4,30650,true))
    }
    @Test fun delayedReconnectAndQueuedCallbacksExpire() {
        val expired=NativeControllerFocusPolicy().apply {focus(true,4,9000);disconnected(4,10000,true);focus(false,4,10100);connected(130001)}
        assertNull(expired.attempt(4,130651,true))
        assertNull(episode().attempt(4,32501,true))
    }
    @Test fun exactHomeFromDisconnectCanAuthorizeReconnectMuchLaterOnlyOnce() {
        val evidence=NativeControllerHomeEvidence().apply {event(true,10200,10220)}
        assertTrue(evidence.authorize(request(),30650))
        assertFalse(evidence.authorize(request(),30651))
    }
    @Test fun duplicateHomeAtReconnectPreservesTheEarlierCorrelatedHome() {
        val evidence=NativeControllerHomeEvidence().apply {event(true,10200,10220);event(true,30600,30620)}
        assertTrue(evidence.authorize(request(),30650))
    }
    @Test fun settingsOrNotificationAfterAuthorizationRevokesTheFinalCommitEvenAfterReturningHome() {
        val evidence=NativeControllerHomeEvidence().apply {event(true,10200,10220)}
        val commits=NativeControllerFocusCommit()
        assertTrue(evidence.authorize(request(),30650))
        val authorization=commits.grant("session",517,4,30650,evidence.revision)
        evidence.event(false,30700,30700) // Settings, notifications, or an owned phone dialog.
        evidence.event(true,30720,30720)
        assertNull(commits.consume(authorization,"session",30750,evidence.revision))
        assertNull(commits.consume(authorization,"session",30751,evidence.revision))
    }
    @Test fun finalCommitIsBoundToTheOriginalSessionTaskAndDisplayAndRunsOnlyOnce() {
        val evidence=NativeControllerHomeEvidence().apply {event(true,10200,10220)}
        val commits=NativeControllerFocusCommit()
        assertTrue(evidence.authorize(request(),30650))
        val authorization=commits.grant("session",517,4,30650,evidence.revision)
        evidence.event(true,30700,30700) // A duplicate of the same safe launcher is not a foreign window.
        val permit=commits.consume(authorization,"session",30750,evidence.revision)
        assertNotNull(permit);assertEquals(517,permit!!.task);assertEquals(4,permit.display)
        assertNull(commits.consume(authorization,"session",30751,evidence.revision))
    }
    @Test fun staleSupersededWrongSessionAndFutureCommitCannotMoveATask() {
        fun grant()=NativeControllerFocusCommit().also {it.grant("session",517,4,30650,0)}
        assertNull(grant().consume(1,"session",31151,0))
        assertNull(grant().consume(1,"session",30649,0))
        assertNull(grant().consume(1,"another-session",30750,0))
        val replaced=grant()
        val current=replaced.grant("next-session",518,4,30700,0)
        assertNull(replaced.consume(1,"session",30750,0))
        assertNotNull(replaced.consume(current,"next-session",30750,0))
    }
    @Test fun settingsNotificationsAndMismatchedHomePermanentlyCancelTheEpisode() {
        for(foreignAt in listOf(10050L,20000L,30649L)) {
            val evidence=NativeControllerHomeEvidence().apply {
                event(true,10200,10220);event(false,foreignAt,foreignAt)
                event(true,30600,30600) // Closing Settings to Home cannot rearm it.
            }
            assertFalse(evidence.authorize(request(),30650))
        }
    }
    @Test fun absentStaleUnrelatedOrOutOfOrderHomeCannotAuthorizeRecovery() {
        assertFalse(NativeControllerHomeEvidence().authorize(request(),30650))
        assertFalse(NativeControllerHomeEvidence().apply {event(true,10200,10701)}.authorize(request(),30650))
        assertFalse(NativeControllerHomeEvidence().apply {event(true,9000,9000)}.authorize(request(),30650))
        assertFalse(NativeControllerHomeEvidence().apply {event(true,20000,20000)}.authorize(request(),30650))
        assertFalse(NativeControllerHomeEvidence().apply {event(true,10200,10199)}.authorize(request(),30650))
    }
    @Test fun lockServiceDetachAndStaleRequestsRevokeHomeEvidence() {
        val cancelled=NativeControllerHomeEvidence().apply {event(true,10200,10220);cancel(20000)}
        assertFalse(cancelled.authorize(request(),30650))
        assertFalse(NativeControllerHomeEvidence().apply {event(true,10200,10220)}.authorize(request(),33001))
    }
}
