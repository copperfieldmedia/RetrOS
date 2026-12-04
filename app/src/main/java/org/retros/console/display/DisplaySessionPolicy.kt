package org.retros.console.display

import org.retros.console.input.ReturnWindowPolicy

internal enum class DisplayWindowResult { IGNORED, RUNTIME, FRONTEND, OTHER_APP, EXPIRED }

/** Process-local consent and launch observation; no persisted setting can arm phone blackout. */
internal class DisplaySessionPolicy {
    var armed=false;private set
    var runtimePackage: String?=null;private set
    var runtimeDisplay=-1;private set
    var requestedRuntimeDisplay=-1;private set
    var runtimeObserved=false;private set
    private var launchDeadline=0L
    private var generation=0L

    fun restore() {generation++;armed=false}
    fun activate() {generation++;armed=true}
    fun choiceToken()=generation
    fun choiceIsCurrent(token: Long)=token==generation
    fun completeChoice(token: Long,enable: Boolean): Boolean {
        if(!choiceIsCurrent(token))return false
        armed=enable
        return true
    }
    fun clearRuntime(){runtimePackage=null;runtimeDisplay=-1;requestedRuntimeDisplay=-1;runtimeObserved=false;launchDeadline=0}
    fun launch(pkg: String?,display: Int,now: Long) {
        clearRuntime()
        if(pkg.isNullOrBlank())return
        runtimePackage=pkg;requestedRuntimeDisplay=display;launchDeadline=now+10000
    }
    fun expire(now: Long): Boolean {
        if(runtimePackage==null || runtimeObserved || now<launchDeadline)return false
        clearRuntime();restore();return true
    }
    fun currentRuntimeDisplay()=if(runtimeObserved)runtimeDisplay else -1
    fun readyForBlackout()=runtimePackage==null || (runtimeObserved && runtimeDisplay>0)

    fun window(pkg: String?,own: String,className: String?,fullScreen: Boolean,systemPackage: Boolean,
               activeBlackout: Boolean,now: Long,observedDisplay: Int?=null): DisplayWindowResult {
        // Expiry must precede any overlay or matching-package exception.
        if(expire(now))return DisplayWindowResult.EXPIRED
        if(activeBlackout && pkg==own && className=="org.retros.console.display.PhoneBlackoutView")return DisplayWindowResult.IGNORED
        // OPPO's small phone sidebar reports a window change when HDMI focus moves.
        // Only the verified system overlay on display 0 is exempt; its activities,
        // external windows, unknown placement and other packages still restore.
        if(armed && (activeBlackout || requestedRuntimeDisplay>0 || currentRuntimeDisplay()>0) &&
            ReturnWindowPolicy.phoneSidebar(pkg,className,fullScreen,systemPackage,observedDisplay))return DisplayWindowResult.IGNORED
        if(runtimePackage!=null && ReturnWindowPolicy.gameOverlay(pkg,className,fullScreen,systemPackage))return DisplayWindowResult.IGNORED
        if(runtimePackage!=null && pkg==runtimePackage) {
            runtimeObserved=true
            // Launch options are a request. Only the runtime's observed window
            // proves where it appeared; unknown/phone windows must stay visible.
            runtimeDisplay=observedDisplay?.takeIf {it>=0} ?: -1
            return DisplayWindowResult.RUNTIME
        }
        if(pkg==own) {
            if(runtimePackage!=null && !runtimeObserved)return DisplayWindowResult.IGNORED
            clearRuntime();return DisplayWindowResult.FRONTEND
        }
        clearRuntime();restore();return DisplayWindowResult.OTHER_APP
    }
}
