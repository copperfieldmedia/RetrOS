package org.retros.console.input

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

data class PadBinding(val key: Int?=null,val axis: Int?=null,val sign: Int=1,val center: Float=0f) {
    init {require((key==null)!=(axis==null));require(key==null || key in 1..400);require(axis==null || axis in 0..63);require(sign in listOf(-1,1));require(center.isFinite() && center in -1f..1f)}
    fun json()=JSONObject().put("key",key ?: JSONObject.NULL).put("axis",axis ?: JSONObject.NULL).put("sign",sign).put("center",center.toDouble())
    fun amount(value: Float): Float {
        if(!value.isFinite())return 0f
        val extent=if(sign>0)1f-center else 1f+center
        return if(extent<.01f)0f else ((value-center)*sign/extent).coerceIn(0f,1f)
    }
}
data class PadControl(val id: String,val label: String,val key: Int?=null)
data class NativeControllerProfile(val name: String,val bindings: Map<String,PadBinding>)

object NativeControllerProfiles {
    val controls=listOf(
        PadControl("up","D-pad up",19),PadControl("down","D-pad down",20),PadControl("left","D-pad left",21),PadControl("right","D-pad right",22),
        PadControl("south","Bottom face button · A / Cross",96),PadControl("east","Right face button · B / Circle",97),
        PadControl("west","Left face button · X / Square",99),PadControl("north","Top face button · Y / Triangle",100),
        PadControl("start","Start / Menu / Options",108),PadControl("select","Select / View / Share",109),
        PadControl("l1","Left shoulder · L1 / LB",102),PadControl("r1","Right shoulder · R1 / RB",103),
        PadControl("l2","Left trigger · L2 / LT",104),PadControl("r2","Right trigger · R2 / RT",105),
        PadControl("l3","Left stick click · L3",106),PadControl("r3","Right stick click · R3",107),
        PadControl("lx-","Left stick left"),PadControl("lx+","Left stick right"),PadControl("ly-","Left stick up"),PadControl("ly+","Left stick down"),
        PadControl("rx-","Right stick left"),PadControl("rx+","Right stick right"),PadControl("ry-","Right stick up"),PadControl("ry+","Right stick down")
    )
    val axes=listOf(MotionEvent.AXIS_X,MotionEvent.AXIS_Y,MotionEvent.AXIS_Z,MotionEvent.AXIS_RZ,MotionEvent.AXIS_RX,MotionEvent.AXIS_RY,MotionEvent.AXIS_HAT_X,MotionEvent.AXIS_HAT_Y,MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_BRAKE,MotionEvent.AXIS_GAS)
    fun isPad(device: InputDevice?)=device!=null && !device.isVirtual && (device.sources and InputDevice.SOURCE_GAMEPAD==InputDevice.SOURCE_GAMEPAD || device.sources and InputDevice.SOURCE_JOYSTICK==InputDevice.SOURCE_JOYSTICK)
    fun identity(device: InputDevice): String {
        val stable=if(device.vendorId!=0 || device.productId!=0)"${device.vendorId}:${device.productId}:${device.name}" else "${device.descriptor}:${device.name}"
        return MessageDigest.getInstance("SHA-256").digest(stable.toByteArray()).joinToString(""){"%02x".format(it)}
    }
    fun encode(profile: NativeControllerProfile): String {
        require(profile.name.length in 1..200 && profile.bindings.keys.all {id->controls.any {it.id==id}})
        return JSONObject().put("schema",1).put("name",profile.name).put("bindings",JSONObject().apply {profile.bindings.forEach {(id,b)->put(id,b.json())}}).toString()
    }
    fun parse(raw: String): NativeControllerProfile {
        require(raw.length<=16384)
        val j=JSONObject(raw);require(j.getInt("schema")==1)
        val b=j.getJSONObject("bindings");require(b.length()<=controls.size)
        return NativeControllerProfile(j.getString("name"),b.keys().asSequence().associateWith {id ->
            require(controls.any {it.id==id});val v=b.getJSONObject(id)
            PadBinding(if(v.isNull("key"))null else v.getInt("key"),if(v.isNull("axis"))null else v.getInt("axis"),v.getInt("sign"),v.optDouble("center",0.0).toFloat())
        }).also {encode(it)}
    }
    private fun file(context: Context,device: InputDevice)=File(File(context.filesDir,"native-controller-profiles"),identity(device)+".json")
    fun load(context: Context,device: InputDevice): NativeControllerProfile?=runCatching {
        val f=file(context,device);require(f.length() in 1..16384)
        AtomicFile(f).openRead().bufferedReader().use {parse(it.readText())}
    }.getOrNull()
    fun save(context: Context,device: InputDevice,profile: NativeControllerProfile) {
        val f=file(context,device);check(f.parentFile!!.mkdirs() || f.parentFile!!.isDirectory)
        val data=encode(profile).toByteArray();val atomic=AtomicFile(f);val stream=atomic.startWrite()
        try {stream.write(data);atomic.finishWrite(stream)}catch(e: Exception){atomic.failWrite(stream);throw e}
    }
    fun value(event: MotionEvent,axis: Int): Float {
        val raw=event.getAxisValue(axis);if(!raw.isFinite())return 0f
        val range=event.device?.getMotionRange(axis,event.source) ?: event.device?.getMotionRange(axis)
        if(axis in listOf(MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_BRAKE,MotionEvent.AXIS_GAS)) {
            return if(range!=null && range.range>0)((raw-range.min)/range.range).coerceIn(0f,1f) else raw.coerceIn(0f,1f)
        }
        return if(range!=null && abs(raw)<=range.flat)0f else raw.coerceIn(-1f,1f)
    }
}

/** Capture exists only while the explicit wizard is visible; unrelated keyboard input is ignored. */
object NativePadCapture {
    var key: ((KeyEvent)->Unit)?=null
    var motion: ((MotionEvent)->Unit)?=null
    fun key(event: KeyEvent): Boolean {val capture=key ?: return false;if(event.keyCode in setOf(KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE) || !NativeControllerProfiles.isPad(event.device))return false;capture(event);return true}
    fun motion(event: MotionEvent): Boolean {val capture=motion ?: return false;if(!NativeControllerProfiles.isPad(event.device))return false;capture(event);return true}
}

class NativePadMapper(private val profile: NativeControllerProfile?) {
    private val held=mutableSetOf<Int>()
    private var values=emptyMap<Int,Float>()
    internal fun key(code: Int,pressed: Boolean){if(pressed)held.add(code)else held.remove(code)}
    fun key(event: KeyEvent){if(event.action in setOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))key(event.keyCode,event.action==KeyEvent.ACTION_DOWN)}
    fun motion(event: MotionEvent){values=NativeControllerProfiles.axes.filter {event.device?.getMotionRange(it)!=null}.associateWith {NativeControllerProfiles.value(event,it)}}
    internal fun motion(samples: Map<Int,Float>){values=samples.filterValues {it.isFinite()}.mapValues {it.value.coerceIn(-1f,1f)}}
    private fun amount(binding: PadBinding)=binding.key?.let {if(it in held)1f else 0f} ?: binding.amount(values[binding.axis] ?: binding.center)
    fun keys(): Set<Int> = if(profile==null)held.toSet()+buildSet {
        if(maxOf(values[MotionEvent.AXIS_LTRIGGER] ?: 0f,values[MotionEvent.AXIS_BRAKE] ?: 0f)>.5f)add(104)
        if(maxOf(values[MotionEvent.AXIS_RTRIGGER] ?: 0f,values[MotionEvent.AXIS_GAS] ?: 0f)>.5f)add(105)
    } else NativeControllerProfiles.controls.mapNotNull {c->c.key?.takeIf {profile.bindings[c.id]?.let(::amount)?.let {it>.5f}==true}}.toSet()
    fun axis(id: String,default: Int): Float {
        if(profile!=null && ("$id+" in profile.bindings || "$id-" in profile.bindings))return (
            (profile.bindings["$id+"]?.let(::amount) ?: 0f)-(profile.bindings["$id-"]?.let(::amount) ?: 0f)
        )
        if(profile==null) {
            values[default]?.let {return it}
            // Some USB pads use RX/RY, while Android Bluetooth pads commonly use Z/RZ.
            val fallback=when(id){"rx"->MotionEvent.AXIS_RX;"ry"->MotionEvent.AXIS_RY;else->null}
            fallback?.let {values[it]?.let {v->return v}}
        }
        // Digital-only pads can navigate analogue-only N64/GameCube games too.
        val keys=keys()
        return when(id){
            "lx"->hat(MotionEvent.AXIS_HAT_X).takeIf {it!=0f} ?: ((if(22 in keys)1f else 0f)-(if(21 in keys)1f else 0f))
            "ly"->hat(MotionEvent.AXIS_HAT_Y).takeIf {it!=0f} ?: ((if(20 in keys)1f else 0f)-(if(19 in keys)1f else 0f))
            else->0f
        }
    }
    fun trigger(left: Boolean): Float {
        val id=if(left)"l2" else "r2"
        if(profile!=null)return profile.bindings[id]?.let(::amount) ?: 0f
        return maxOf(if((if(left)104 else 105) in held)1f else 0f,
            values[if(left)MotionEvent.AXIS_LTRIGGER else MotionEvent.AXIS_RTRIGGER] ?: 0f,
            values[if(left)MotionEvent.AXIS_BRAKE else MotionEvent.AXIS_GAS] ?: 0f)
    }
    fun canonicalKey(raw: Int): Int?=if(profile==null)raw else
        NativeControllerProfiles.controls.firstOrNull {it.key!=null && profile.bindings[it.id]?.key==raw}?.key
    fun menuAxes(): Pair<Float,Float> {
        val keys=keys()
        fun direction(negative: Int,positive: Int)=(if(positive in keys)1f else 0f)-(if(negative in keys)1f else 0f)
        return (hat(MotionEvent.AXIS_HAT_X).takeIf {abs(it)>.2f} ?: direction(21,22).takeIf {it!=0f} ?: axis("lx",MotionEvent.AXIS_X)) to
            (hat(MotionEvent.AXIS_HAT_Y).takeIf {abs(it)>.2f} ?: direction(19,20).takeIf {it!=0f} ?: axis("ly",MotionEvent.AXIS_Y))
    }
    fun mappedRightStick(): Pair<Float,Float>? {
        if(profile==null || profile.bindings.keys.none {it=="rx+" || it=="rx-" || it=="ry+" || it=="ry-"})return null
        return axis("rx",MotionEvent.AXIS_Z) to axis("ry",MotionEvent.AXIS_RZ)
    }
    fun menuAxisButtons(config: ControllerConfig=ControllerBindings.config.value,includeTabs:Boolean=false): Set<Int> {
        val actions=if(includeTabs)setOf(config.confirm,config.back,config.previous,config.next) else setOf(config.confirm,config.back)
        if(profile==null)return keys().filterTo(mutableSetOf()) {it in actions && it !in held}
        return NativeControllerProfiles.controls.mapNotNull {control ->
            control.key?.takeIf {it in actions && profile.bindings[control.id]?.let {binding -> binding.axis!=null && amount(binding)>.5f}==true}
        }.toSet()
    }
    fun hat(axis: Int): Float=if(profile==null)values[axis] ?: 0f else 0f
    fun clear(){held.clear();values=emptyMap()}
}

/** Axis-bound confirm/back behave as clicks on release, never repeat while held. */
internal class NativeMenuAxisClicks {
    private var held=emptySet<Int>()
    fun update(current: Set<Int>): Set<Int> {
        val released=held-current
        held=current.toSet()
        return released
    }
    fun reset(){held=emptySet()}
}
