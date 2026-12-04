package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test

class NativeDisplayReattachmentTest {
    private fun pending(): Pair<NativeDisplayReattachment,NativeDisplayReattachment.Request> {
        val policy=NativeDisplayReattachment()
        policy.observe(setOf(4))
        return policy to requireNotNull(policy.begin(0,true,1000))
    }

    @Test fun reconnectUsesCurrentOutputAndOnlyOneRequestCanMoveTheExistingPhoneSession() {
        val (policy,request)=pending()
        assertTrue(policy.consume(request,4,0,true,1200))
        assertFalse(policy.consume(request,4,0,true,1201))
        assertNull(policy.begin(0,true,3000))
        policy.observe(emptySet())
        policy.observe(setOf(12))
        val replacement=requireNotNull(policy.begin(0,true,4000))
        assertTrue(policy.consume(replacement,12,0,true,4200))
    }

    @Test fun removedOrReplacedOutputRejectsAnAlreadyAuthorizedReply() {
        for(outputs in listOf(emptySet(),setOf(12))) {
            val (policy,request)=pending()
            policy.observe(outputs)
            assertFalse(policy.consume(request,4,0,true,1200))
        }
    }

    @Test fun focusLossPauseDialogUserLeaveExitOrResumeCancelsEvenIfFocusReturns() {
        val (policy,request)=pending()
        policy.cancel()
        assertFalse(policy.consume(request,4,0,true,1200))
        assertNull(policy.begin(0,true,3000))
    }

    @Test fun unsafePhoneAbsentOutputAndAlreadyExternalWindowsCannotRequestAMove() {
        val policy=NativeDisplayReattachment()
        assertNull(policy.begin(0,true,1000))
        policy.observe(setOf(-1,0,65536))
        assertNull(policy.begin(0,true,1000))
        policy.observe(setOf(4))
        assertNull(policy.begin(0,false,1000))
        assertNull(policy.begin(4,true,1000))
        assertNotNull(policy.begin(0,true,1000))
    }

    @Test fun staleDeniedWrongTargetOrLostFocusRepliesCannotMoveOrRetryForever() {
        for((target,display,safe,time) in listOf(
            listOf(4,0,1,2501),listOf(4,0,1,999),listOf(0,0,1,1200),
            listOf(12,0,1,1200),listOf(4,12,1,1200),listOf(4,0,0,1200))) {
            val (policy,request)=pending()
            assertFalse(policy.consume(request,target,display,safe==1,time.toLong()))
            assertNull(policy.begin(0,true,5000))
        }
    }
}
