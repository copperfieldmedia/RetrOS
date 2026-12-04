package org.retros.console.input

import android.content.Context
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow

data class ControllerConfig(val confirm: Int=96,val back: Int=97,val menu: Int=108,val previous: Int=102,val next: Int=103,val combo: Set<Int> = setOf(108,109),val holdMs: Long=2000,val returnEnabled: Boolean=false,val retroArchReturn: String="auto")

/** Only controller button bindings; no typed text or account input is recorded. */
object ControllerBindings {
    val config=MutableStateFlow(ControllerConfig())
    private var preferences: android.content.SharedPreferences?=null
    val buttons=listOf(96,97,99,100,98,101,102,103,104,105,106,107,108,109)+(188..203)
    fun label(code: Int)=if(code in 188..203) "Button ${code-187}" else mapOf(96 to "A",97 to "B",98 to "C",99 to "X",100 to "Y",101 to "Z",102 to "L1",103 to "R1",104 to "L2",105 to "R2",106 to "L3",107 to "R3",108 to "Start",109 to "Select")[code] ?: KeyEvent.keyCodeToString(code)
    fun init(context: Context) {
        val p=context.getSharedPreferences("controller-bindings",Context.MODE_PRIVATE);preferences=p
        val defaults=ControllerConfig()
        val values=listOf("confirm","back","menu","previous","next").mapIndexed {i,k ->p.getInt(k,listOf(96,97,108,102,103)[i])}
        val valid=values.all {it in buttons} && values.distinct().size==5
        val combo=p.getString("combo",null)?.split(',')?.mapNotNull(String::toIntOrNull)?.toSet()?.takeIf {it.size in 2..3 && it.all {code->code in buttons}} ?: defaults.combo
        config.value=ControllerConfig(if(valid)values[0] else 96,if(valid)values[1] else 97,if(valid)values[2] else 108,if(valid)values[3] else 102,if(valid)values[4] else 103,combo,p.getLong("hold",defaults.holdMs).coerceIn(600,2000),p.getBoolean("enabled",false),p.getString("retroarch_return","auto")?.takeIf {it in RetroArchInputPolicy.methods} ?: "auto")
    }
    fun save(value: ControllerConfig) {
        require(value.combo.size in 2..3 && value.combo.all {it in buttons})
        require(value.retroArchReturn in RetroArchInputPolicy.methods)
        config.value=value
        preferences?.edit()?.putInt("confirm",value.confirm)?.putInt("back",value.back)?.putInt("menu",value.menu)?.putInt("previous",value.previous)?.putInt("next",value.next)?.putString("combo",value.combo.sorted().joinToString(","))?.putLong("hold",value.holdMs)?.putBoolean("enabled",value.returnEnabled)?.putString("retroarch_return",value.retroArchReturn)?.apply()
        ReturnSession.resetKeys?.invoke()
    }
    fun bind(action: Int,code: Int) {
        require(code in buttons)
        val c=config.value;val list=mutableListOf(c.confirm,c.back,c.menu,c.previous,c.next)
        val old=list[action];val other=list.indexOf(code);if(other>=0)list[other]=old;list[action]=code
        save(c.copy(confirm=list[0],back=list[1],menu=list[2],previous=list[3],next=list[4]))
    }
    var capture: ((KeyEvent)->Unit)?=null
    fun captureEvent(event: KeyEvent): Boolean {
        val listener=capture ?: return false
        if(event.keyCode !in buttons)return false
        listener(event);return true
    }
    fun menu(code: Int)=code==config.value.menu || code==KeyEvent.KEYCODE_F1 || code==KeyEvent.KEYCODE_MENU
    val tabs=kotlinx.coroutines.channels.Channel<Int>(kotlinx.coroutines.channels.Channel.CONFLATED)
    fun stepTab(direction: Int) { tabs.trySend(direction) }
}
