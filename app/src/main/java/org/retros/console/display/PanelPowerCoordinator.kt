package org.retros.console.display

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PanelPowerResult(val available: Boolean,val offRequested: Boolean=false)
internal enum class PanelPowerPhase { ON, REQUESTING_OFF, OFF, RESTORING, UNCONFIRMED }
internal data class PanelPowerState(
    val available: Boolean=false,val phase: PanelPowerPhase=PanelPowerPhase.ON,val failedOffRequests: Long=0
)

/**
 * A single caller owns the backend. Requests and acknowledgements are serialized on [scope]'s
 * dispatcher; [exchange] must move blocking work off it. A changed request bypasses heartbeat delay.
 */
internal class PanelPowerCoordinator(scope: CoroutineScope,private val exchange: suspend (Int?)->PanelPowerResult,
                                     private val heartbeatMs: Long=750) {
    private val mutable=MutableStateFlow(PanelPowerState())
    val state: StateFlow<PanelPowerState> = mutable.asStateFlow()
    private val wake=Channel<Unit>(Channel.CONFLATED)
    private var desired: Int?=null
    private var revision=0L
    // An OFF may have reached the helper even if its reply was lost or failed.
    private var mayBeOff=false
    private val worker=scope.launch {
        while(isActive) {
            wake.tryReceive()
            val sentRevision=revision
            val target=desired
            if(target!=null)mayBeOff=true
            val result=try {exchange(target)}catch(e: CancellationException){throw e}catch(_: Exception){PanelPowerResult(false)}
            // In particular, a late OFF reply cannot cancel Restore or announce OFF again.
            if(sentRevision!=revision)continue
            if(target!=null) {
                if(result.available && result.offRequested)mutable.value=mutable.value.copy(available=true,phase=PanelPowerPhase.OFF)
                else {
                    desired=null;revision++
                    mutable.value=mutable.value.copy(available=false,phase=PanelPowerPhase.RESTORING,
                        failedOffRequests=mutable.value.failedOffRequests+1)
                    continue // Attempt ON immediately, including after a lost OFF acknowledgement.
                }
            } else if(result.available && !result.offRequested) {
                mayBeOff=false
                mutable.value=mutable.value.copy(available=true,phase=PanelPowerPhase.ON)
            } else {
                mutable.value=mutable.value.copy(available=false,
                    phase=if(mayBeOff)PanelPowerPhase.UNCONFIRMED else PanelPowerPhase.ON)
            }
            withTimeoutOrNull(heartbeatMs){wake.receive()}
        }
    }

    fun requestOff(externalDisplay: Int) {
        require(externalDisplay>0)
        if(desired==externalDisplay)return
        desired=externalDisplay;revision++
        mutable.value=mutable.value.copy(phase=PanelPowerPhase.REQUESTING_OFF)
        wake.trySend(Unit)
    }

    fun restore() {
        if(desired!=null) {desired=null;revision++}
        if(mayBeOff && mutable.value.phase!=PanelPowerPhase.RESTORING)
            mutable.value=mutable.value.copy(phase=PanelPowerPhase.RESTORING)
        else if(!mayBeOff)mutable.value=mutable.value.copy(phase=PanelPowerPhase.ON)
        wake.trySend(Unit)
    }

    /** Stops observation; the helper's independent lease guardian remains the process-death fallback. */
    fun close(){worker.cancel();wake.close()}
}
