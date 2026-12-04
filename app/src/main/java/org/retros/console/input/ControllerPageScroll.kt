package org.retros.console.input

import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.sign

val LocalControllerScrollPriority=compositionLocalOf {0}

/** Routes the right stick only to the topmost RetrOS scroll container. No system input injection. */
object ControllerPageScroll {
    data class Drive(val target: Long=0,val velocity: Float=0f)
    private val targets=linkedMapOf<Long,Int>()
    private var horizontalHeld=false
    private var serial=0L
    val drive=MutableStateFlow(Drive())
    fun register(priority: Int): Long {val id=++serial;targets[id]=priority;reset();return id}
    fun unregister(id: Long){targets.remove(id);reset()}
    fun reset(){drive.value=Drive()}
    fun releaseStick(){horizontalHeld=false;reset()}
    internal fun velocity(value: Float,flat: Float=.22f): Float {
        if(!value.isFinite())return 0f
        val dead=flat.coerceIn(.18f,.45f);val magnitude=((abs(value)-dead)/(1-dead)).coerceIn(0f,1f)
        return sign(value)*magnitude*magnitude*1500f
    }
    fun motion(event: MotionEvent,onTab: ((Int)->Unit)?=null, mappedStick: Pair<Float,Float>?=null): Boolean =
        motion(event,event.device,onTab,mappedStick)
    internal fun motion(event: MotionEvent,device: InputDevice?,onTab: ((Int)->Unit)?=null,mappedStick: Pair<Float,Float>?=null): Boolean {
        if(!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action!=MotionEvent.ACTION_MOVE)return false
        val target=targets.entries.maxWithOrNull(compareBy<Map.Entry<Long,Int>> {it.value}.thenBy {it.key})?.key ?: return false
        if(device==null)return false
        // Android's common Z/RZ and alternative RX/RY pairs; never treat a lone trigger as a stick.
        val axis=when {
            device.getMotionRange(MotionEvent.AXIS_RX)!=null && device.getMotionRange(MotionEvent.AXIS_RY)!=null->MotionEvent.AXIS_RY
            device.getMotionRange(MotionEvent.AXIS_Z)!=null && device.getMotionRange(MotionEvent.AXIS_RZ)!=null && (device.getMotionRange(MotionEvent.AXIS_RZ)?.min ?: 0f)<0f->MotionEvent.AXIS_RZ
            else->null
        }
        if(axis==null && mappedStick==null)return false
        val x=mappedStick?.first ?: event.getAxisValue(if(axis==MotionEvent.AXIS_RY) MotionEvent.AXIS_RX else MotionEvent.AXIS_Z)
        val y=mappedStick?.second ?: event.getAxisValue(requireNotNull(axis))
        if(abs(x)<.35f) horizontalHeld=false
        if(onTab!=null && targets[target]==0 && abs(x)>.72f && abs(x)>abs(y)*1.4f) {
            if(!horizontalHeld) onTab(if(x>0) 1 else -1)
            horizontalHeld=true;reset();return true
        }
        val deadzone=if(mappedStick!=null || axis==null).22f else maxOf(.22f,device.getMotionRange(axis)?.flat ?: 0f)
        val next=velocity(y,deadzone)
        val consumed=next!=0f || drive.value.velocity!=0f
        drive.value=Drive(target,next)
        return consumed
    }
}

/** Velocity is in dp/s. Use elapsed time so 60 and 120 Hz travel the same distance. */
internal fun stickVelocity(previous: Float, target: Float, dt: Float, coast: Boolean): Float {
    if(!coast || previous*target<0f)return target
    if(target==0f) {
        val next=previous*kotlin.math.exp(-17f*dt)
        return if(abs(next)<12f)0f else next
    }
    return target+(previous-target)*kotlin.math.exp(-31f*dt)
}

@Composable fun ControllerScrollTarget(state: ScrollableState,priority: Int=LocalControllerScrollPriority.current) {
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val density=LocalDensity.current.density
    var token by remember {mutableLongStateOf(0)}
    DisposableEffect(state,priority){val registered=ControllerPageScroll.register(priority);token=registered;onDispose {ControllerPageScroll.unregister(registered)}}
    val coast=org.retros.console.theme.LocalMotion.current.animated
    LaunchedEffect(state,token,lifecycle,density,coast) {
        if(token==0L)return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while(true) {
                    val start=ControllerPageScroll.drive.first {it.target==token && it.velocity!=0f}
                    var velocity=start.velocity
                    var last=withFrameNanos {it}
                    while(true) {
                        val now=withFrameNanos {it}
                        val target=ControllerPageScroll.drive.value
                        if(target.target!=token)break
                        val dt=((now-last)/1_000_000_000f).coerceIn(0f,.05f)
                        last=now
                        velocity=stickVelocity(velocity,target.velocity,dt,coast)
                        if(velocity==0f)break
                        val moved=state.scrollBy(velocity*density*dt)
                        if(moved==0f && dt>0f) {
                            if(target.velocity!=0f)ControllerPageScroll.drive.first {it!=target}
                            break
                        }
                    }
                }
            } finally {ControllerPageScroll.reset()}
        }
    }
}
