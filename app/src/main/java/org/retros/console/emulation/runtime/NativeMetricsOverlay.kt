package org.retros.console.emulation.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.retros.console.emulation.settings.HostSettings

@Composable internal fun BoxScope.NativeMetricsOverlay(state: SessionStatus,settings: HostSettings,core: String) {
    if(!settings.metricsEnabled || !state.ready || settings.metricsMask==0)return
    val context=LocalContext.current
    val slow by produceState(0L to "Unavailable",settings.metricsMask) {
        if(settings.metricsMask and (32 or 128)==0)return@produceState
        while(true) {
            value=withContext(Dispatchers.Default) {
                val memory=if(settings.metricsMask and 32!=0)android.os.Debug.getPss()/1024 else 0L
                val thermal=if(android.os.Build.VERSION.SDK_INT>=29)when(context.getSystemService(android.os.PowerManager::class.java).currentThermalStatus) {
                    0->"Normal";1->"Light";2->"Moderate";3->"Severe";4->"Critical";5->"Emergency";else->"Shutdown"
                } else "Unavailable"
                memory to thermal
            };delay(2000)
        }
    }
    fun included(bit: Int)=settings.metricsMask and bit!=0
    val text=buildList {
        if(included(1))add((if(core=="dolphin")"%.1f VI/s" else "%.1f FPS").format(state.fps))
        if(included(2))add(state.engineSpeedPercent?.let {"Speed %.0f%%".format(it)} ?: if(state.targetFps>0)"Speed %.0f%%".format(state.fps/state.targetFps*100) else "Speed unavailable")
        if(included(4))add(if(state.fps>0)"Interval %.1f ms".format(1000/state.fps) else "Interval —")
        if(included(8))add("${state.width} × ${state.height}")
        if(included(16))add(if(core=="dolphin")"Audio: Dolphin managed" else "Audio ${state.sampleRate/1000} kHz · ${state.audioUnderruns} underruns")
        if(included(32))add("Process ${slow.first} MiB")
        if(included(64))add("Session ${state.playedMillis/60000}m ${state.playedMillis/1000%60}s")
        if(included(128))add("Thermal: ${slow.second}")
    }.joinToString("\n")
    val alignment=when(settings.metricsPosition){"top-right"->Alignment.TopEnd;"bottom-left"->Alignment.BottomStart;"bottom-right"->Alignment.BottomEnd;else->Alignment.TopStart}
    Text(text,Modifier.align(alignment).padding(horizontal=12.dp,vertical=if(settings.metricsPosition=="top-right")64.dp else 12.dp)
        .background(Color.Black.copy(alpha=.72f),RoundedCornerShape(8.dp)).padding(10.dp),color=Color.White,fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=17.sp)
}
