package org.retros.console.input
import kotlin.math.abs
class AxisNavigator {
    private var direction=0
    private var next=0L
    fun reset() {direction=0;next=0L}
    fun update(x: Float,y: Float,time: Long): Int? {
        val desired=when { abs(x)<.35f && abs(y)<.35f -> 0; abs(x)>=abs(y) && abs(x)>.6f -> if(x<0) 21 else 22; abs(y)>.6f -> if(y<0) 19 else 20; else -> direction }
        if(desired==0) { direction=0; return null }
        if(desired != direction) { direction=desired; next=time+350; return desired }
        if(time>=next) { next=time+130; return desired }
        return null
    }
}
