package org.retros.console

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.display.*
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PanelPowerCoordinatorTest {
    private data class Call(val target: Int?,val at: Long,val answer: CompletableDeferred<PanelPowerResult> = CompletableDeferred())
    private class Harness(val scope: TestScope) {
        val calls=mutableListOf<Call>()
        var active=0
        var maxActive=0
        val coordinator=PanelPowerCoordinator(scope.backgroundScope,{target ->
            active++;maxActive=maxOf(maxActive,active)
            val call=Call(target,scope.testScheduler.currentTime);calls+=call
            try {call.answer.await()}finally{active--}
        })
        fun answer(result: PanelPowerResult){calls.last().answer.complete(result)}
    }

    @Test fun restoreDuringSuspendedOffImmediatelySendsOnAndIgnoresLateOffReply()=runTest {
        val h=Harness(this);runCurrent();h.answer(PanelPowerResult(true));runCurrent()
        h.coordinator.requestOff(12);runCurrent()
        assertEquals(listOf(null,12),h.calls.map {it.target})
        val phases=mutableListOf<PanelPowerPhase>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)){h.coordinator.state.collect {phases+=it.phase}}
        h.coordinator.restore()
        assertEquals(PanelPowerPhase.RESTORING,h.coordinator.state.value.phase)
        val afterRestore=phases.size
        h.answer(PanelPowerResult(true,true));runCurrent()
        assertEquals(listOf(null,12,null),h.calls.map {it.target})
        assertEquals(0L,h.calls.last().at) // No 750 ms heartbeat wait after the suspended exchange.
        assertEquals(PanelPowerPhase.RESTORING,h.coordinator.state.value.phase)
        assertFalse(phases.drop(afterRestore).contains(PanelPowerPhase.OFF))
        h.answer(PanelPowerResult(true));runCurrent()
        assertEquals(PanelPowerPhase.ON,h.coordinator.state.value.phase)
        advanceTimeBy(750);runCurrent()
        assertNull(h.calls.last().target)
        assertEquals(1,h.maxActive)
    }

    @Test fun lostOffReplyAttemptsOnImmediatelyAndFailedRestoreStaysUnconfirmed()=runTest {
        val h=Harness(this);runCurrent();h.answer(PanelPowerResult(true));runCurrent()
        h.coordinator.requestOff(12);runCurrent();h.answer(PanelPowerResult(false));runCurrent()
        assertEquals(listOf(null,12,null),h.calls.map {it.target})
        assertEquals(1L,h.coordinator.state.value.failedOffRequests)
        assertEquals(PanelPowerPhase.RESTORING,h.coordinator.state.value.phase)
        h.answer(PanelPowerResult(false));runCurrent()
        assertEquals(PanelPowerPhase.UNCONFIRMED,h.coordinator.state.value.phase)
        assertFalse(h.coordinator.state.value.available)
        advanceTimeBy(749);runCurrent();assertEquals(3,h.calls.size)
        advanceTimeBy(1);runCurrent();assertEquals(4,h.calls.size);assertNull(h.calls.last().target)
        h.answer(PanelPowerResult(true));runCurrent()
        assertEquals(PanelPowerPhase.ON,h.coordinator.state.value.phase)
        assertEquals(1,h.calls.count {it.target!=null});assertEquals(1,h.maxActive)
    }

    @Test fun restoreDuringLeaseRenewalDoesNotRearmAndExplicitRetryDoesNotWaitForHeartbeat()=runTest {
        val h=Harness(this);runCurrent();h.answer(PanelPowerResult(true));runCurrent()
        h.coordinator.requestOff(12);runCurrent();h.answer(PanelPowerResult(true,true));runCurrent()
        assertEquals(PanelPowerPhase.OFF,h.coordinator.state.value.phase)
        advanceTimeBy(750);runCurrent();assertEquals(12,h.calls.last().target)
        h.coordinator.restore();h.answer(PanelPowerResult(true,true));runCurrent()
        assertNull(h.calls.last().target);assertEquals(750L,h.calls.last().at)
        h.answer(PanelPowerResult(false));runCurrent()
        assertEquals(PanelPowerPhase.UNCONFIRMED,h.coordinator.state.value.phase)
        h.coordinator.restore();runCurrent()
        assertEquals(750L,h.calls.last().at);assertNull(h.calls.last().target)
        assertEquals(PanelPowerPhase.RESTORING,h.coordinator.state.value.phase)
        h.answer(PanelPowerResult(true));runCurrent()
        assertEquals(PanelPowerPhase.ON,h.coordinator.state.value.phase)
        assertEquals(1,h.maxActive)
    }

    @Test fun staleFailureCannotOverrideNewRestoreAndBackendExceptionsDoNotKillRecovery()=runTest {
        val h=Harness(this);runCurrent();h.answer(PanelPowerResult(true));runCurrent()
        h.coordinator.requestOff(12);runCurrent();h.coordinator.restore()
        h.calls.last().answer.completeExceptionally(IOException("lost response"));runCurrent()
        assertNull(h.calls.last().target)
        assertEquals(PanelPowerPhase.RESTORING,h.coordinator.state.value.phase)
        assertEquals(0L,h.coordinator.state.value.failedOffRequests)
        h.answer(PanelPowerResult(true));runCurrent()
        assertEquals(PanelPowerPhase.ON,h.coordinator.state.value.phase)
    }

    @Test fun wrongOnAcknowledgementNeverConfirmsRestoreAndIdleUnavailableHelperIsNotReportedOff()=runTest {
        val h=Harness(this);runCurrent();h.answer(PanelPowerResult(false));runCurrent()
        assertEquals(PanelPowerPhase.ON,h.coordinator.state.value.phase);assertFalse(h.coordinator.state.value.available)
        h.coordinator.requestOff(12);runCurrent();h.answer(PanelPowerResult(true,true));runCurrent()
        h.coordinator.restore();runCurrent();h.answer(PanelPowerResult(true,true));runCurrent()
        assertEquals(PanelPowerPhase.UNCONFIRMED,h.coordinator.state.value.phase)
        assertFalse(h.coordinator.state.value.available)
    }

}
