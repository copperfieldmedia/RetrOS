package org.retros.console.display

/** One reconnect may recover the already-running task; it never authorizes resuming gameplay. */
internal class NativeControllerFocusPolicy {
    data class Request(val display: Int,val disconnectedAt: Long,val lostAt: Long,val reconnectedAt: Long)
    private data class Loss(val display: Int,val at: Long)
    private var focusedDisplay=-1
    private var loss: Loss?=null
    private var disconnectedAt: Long?=null
    private var reconnectedAt: Long?=null
    private var episodeDisplay=-1
    private var previousAttempt: Long?=null

    fun focus(focused: Boolean,display: Int,now: Long) {
        if(focused){cancel();focusedDisplay=display}
        else if(focusedDisplay>0){loss=Loss(focusedDisplay,now);focusedDisplay=-1}
    }
    fun disconnected(display: Int,now: Long,safe: Boolean) {
        val recent=loss?.let {it.display==display && now-it.at in 0..1500}==true
        if(!safe || display<=0 || (focusedDisplay!=display && !recent)){cancel();return}
        disconnectedAt=now;reconnectedAt=null;episodeDisplay=display
    }
    fun connected(now: Long) {
        val disconnected=disconnectedAt ?: return
        if(now-disconnected !in 0..120000){cancel();return}
        reconnectedAt=now
    }
    fun attempt(display: Int,now: Long,safe: Boolean): Request? {
        val disconnected=disconnectedAt ?: return null
        val connected=reconnectedAt ?: return null
        val lost=loss ?: return null
        if(!safe || display!=episodeDisplay || lost.display!=display || now-connected !in 500..2500 ||
            now-disconnected !in 0..122500 ||
            (kotlin.math.abs(lost.at-disconnected)>1500 && lost.at-connected !in 0..1500) ||
            previousAttempt?.let {now-it<5000}==true){cancel();return null}
        val request=Request(display,disconnected,lost.at,connected)
        cancel();previousAttempt=now;return request
    }
    fun cancel(){focusedDisplay=-1;loss=null;disconnectedAt=null;reconnectedAt=null;episodeDisplay=-1}
}

/** Window metadata only: no accessibility content, global task inspection or key filtering. */
internal class NativeControllerHomeEvidence {
    private val homes=ArrayDeque<Long>()
    private var unsafeAt: Long?=null
    private var consumedDisconnect: Long?=null
    var revision=0L;private set
    fun event(exactHome: Boolean,eventTime: Long,now: Long) {
        if(exactHome && now-eventTime in 0..500) {
            while(homes.isNotEmpty() && now-homes.first()>123000)homes.removeFirst()
            if(homes.lastOrNull()!=eventTime)homes.addLast(eventTime)
            while(homes.size>32)homes.removeFirst()
        }else cancel(now)
    }
    fun cancel(now: Long){unsafeAt=now;homes.clear();revision++}
    fun authorize(request: NativeControllerFocusPolicy.Request,now: Long): Boolean {
        if(homes.none {it<=now && it-request.lostAt in -500..1500})return false
        val start=minOf(request.disconnectedAt,request.lostAt)
        if(request.display<=0 || start<0 || request.reconnectedAt-request.disconnectedAt !in 0..120000 ||
            now-request.reconnectedAt !in 500..3000 || now-request.disconnectedAt !in 0..123000 ||
            request.lostAt>now ||
            (kotlin.math.abs(request.lostAt-request.disconnectedAt)>1500 && request.lostAt-request.reconnectedAt !in 0..1500) ||
            unsafeAt?.let {it>=start-500}==true || consumedDisconnect?.let {request.disconnectedAt<=it}==true)return false
        consumedDisconnect=request.disconnectedAt
        return true
    }
}

/** Main-process, single-use authorization. A newer unsafe window revokes an in-flight reply. */
internal class NativeControllerFocusCommit {
    data class Permit(val id: Long,val token: String,val task: Int,val display: Int,val issuedAt: Long,val revision: Long)
    private var nextId=0L
    private var pending: Permit?=null
    fun grant(token: String,task: Int,display: Int,now: Long,revision: Long): Long {
        val permit=Permit(++nextId,token,task,display,now,revision)
        pending=permit
        return permit.id
    }
    fun consume(id: Long,token: String,now: Long,revision: Long): Permit? {
        val permit=pending?.takeIf {it.id==id} ?: return null
        pending=null
        return permit.takeIf {it.token==token && now-it.issuedAt in 0..500 && it.revision==revision}
    }
}
