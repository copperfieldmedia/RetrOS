package org.retros.console.theme

/** Keep the requested average rate when the output refresh is not a multiple of it. */
internal class BackgroundFrameClock(private val interval: Long) {
    private var last: Long?=null
    private var next=0L
    fun step(now: Long): Float? {
        val previous=last
        if(previous==null){last=now;next=now+interval;return null}
        if(now<next)return null
        val elapsed=(now-previous).coerceAtLeast(0)
        next+=((now-next)/interval+1)*interval
        last=now
        return (elapsed/1_000_000_000f).coerceAtMost(.1f)
    }
}
