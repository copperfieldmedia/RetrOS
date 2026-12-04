package org.retros.console.display

/** Fresh focus reported by our own HOME window, not an observation of other applications. */
internal class OwnHomeFocusEvidence {
    private var sequence=-1L
    private var seenAt=-1L
    private var focusAt=-1L
    private var eligible=false
    fun observe(allowed: Boolean,focusedAt: Long,observedAt: Long,order: Long,now: Long,newOwner: Boolean): Boolean {
        if(order<0 || (!newOwner && order<=sequence) || now-observedAt !in 0..500 || focusedAt !in 0..observedAt)return false
        sequence=order;seenAt=observedAt;focusAt=focusedAt;eligible=allowed
        return true
    }
    fun focused(now: Long)=eligible && now-seenAt in 0..1100
    fun focusedAt()=focusAt
    fun clear(){eligible=false;seenAt=-1}
}
