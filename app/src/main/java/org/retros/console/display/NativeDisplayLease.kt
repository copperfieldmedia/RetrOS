package org.retros.console.display

internal enum class NativeDisplayObservation { REJECTED, UPDATED, ADOPTED, RECOVERED }

/** Explicit own-package gameplay ownership. A launch request is never display evidence. */
internal class NativeDisplayLease {
    var token: String?=null;private set
    var display=-1;private set
    var visible=false;private set
    private var deadline=0L
    private var generation=0L
    private var sequence=-1L
    private data class ExpiredCandidate(val token: String,val generation: Long,val sequence: Long)
    private var candidate: ExpiredCandidate?=null
    // Keep current / Switch may still be pending. A request cannot supersede a recoverable owner.
    fun prepare(value: String,now: Long,nextGeneration: Long)=if(token==null && candidate==null)begin(value,now,nextGeneration) else false
    fun begin(value: String,now: Long,nextGeneration: Long=generation+1): Boolean {
        require(value.length in 32..64)
        if(nextGeneration<=generation)return false
        candidate=null;generation=nextGeneration;sequence=-1;token=value;display=-1;visible=false;deadline=now+10000;return true
    }
    fun report(value: String,actual: Int,active: Boolean,now: Long,observedAt: Long=now,order: Long=sequence+1): Boolean {
        if(value!=token || expired(now) || !fresh(now,observedAt,order) || order<=sequence)return false
        require(actual in -1..65535);accept(actual,active,observedAt,order);return true
    }
    /** Caller authenticates the registered token and live lifetime Binder before this atomic step. */
    fun observe(value: String,nextGeneration: Long,actual: Int,active: Boolean,now: Long,observedAt: Long,order: Long): NativeDisplayObservation {
        if(!fresh(now,observedAt,order) || actual !in -1..65535)return NativeDisplayObservation.REJECTED
        if(value==token)return if(nextGeneration==generation && report(value,actual,active,now,observedAt,order))NativeDisplayObservation.UPDATED else NativeDisplayObservation.REJECTED
        if(nextGeneration>generation) {
            // A requested destination, invisible surface, or unknown placement cannot establish ownership.
            if(!active || actual<0)return NativeDisplayObservation.REJECTED
            if(!begin(value,now,nextGeneration))return NativeDisplayObservation.REJECTED
            accept(actual,true,observedAt,order)
            return NativeDisplayObservation.ADOPTED
        }
        val expired=candidate ?: return NativeDisplayObservation.REJECTED
        if(value!=expired.token || nextGeneration!=expired.generation || order<=expired.sequence)return NativeDisplayObservation.REJECTED
        // Invisible reports are not recovery evidence, but older visible reports must not overtake them.
        candidate=expired.copy(sequence=order)
        if(!active || actual<0)return NativeDisplayObservation.REJECTED
        candidate=null;token=value;accept(actual,true,observedAt,order)
        return NativeDisplayObservation.RECOVERED
    }
    /** Only timeout creates a recovery candidate. Active display evidence is removed immediately. */
    fun expire(now: Long): Boolean {
        if(!expired(now))return false
        // One candidate only. Registered identity/liveness, explicit end and supersession govern
        // recovery even after a long device suspend; retaining it grants no display evidence.
        candidate=ExpiredCandidate(token!!,generation,sequence)
        clearActive();return true
    }
    fun end(value: String): Boolean {
        val active=value==token
        val expired=value==candidate?.token
        if(!active && !expired)return false
        if(active)clearActive()
        if(expired)candidate=null
        return true
    }
    private fun clearActive(){token=null;display=-1;visible=false;deadline=0}
    private fun accept(actual: Int,active: Boolean,observedAt: Long,order: Long){sequence=order;display=actual;visible=active;deadline=observedAt+4000}
    private fun fresh(now: Long,observedAt: Long,order: Long)=observedAt>=0 && observedAt<=now && now-observedAt<=2000 && order>=0
    fun expired(now: Long)=token!=null && now>=deadline
    fun currentDisplay()=if(visible)display else -1
}
