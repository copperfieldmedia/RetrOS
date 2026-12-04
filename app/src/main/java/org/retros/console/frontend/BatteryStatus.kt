package org.retros.console.frontend

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.retros.console.theme.LocalTokens

@Composable fun BatteryStatus(modifier: Modifier=Modifier) {
    val context=LocalContext.current.applicationContext
    var percent by remember {mutableIntStateOf(-1)}
    var charging by remember {mutableStateOf(false)}
    DisposableEffect(context) {
        fun update(intent: Intent?) {
            val level=intent?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
            val scale=intent?.getIntExtra(BatteryManager.EXTRA_SCALE,100) ?: 100
            percent=if(level>=0 && scale>0)(level*100/scale).coerceIn(0,100) else -1
            charging=intent?.getIntExtra(BatteryManager.EXTRA_STATUS,-1) in listOf(BatteryManager.BATTERY_STATUS_CHARGING,BatteryManager.BATTERY_STATUS_FULL)
        }
        val receiver=object: BroadcastReceiver(){override fun onReceive(c: Context?,i: Intent?){update(i)}}
        update(ContextCompat.registerReceiver(context,receiver,IntentFilter(Intent.ACTION_BATTERY_CHANGED),ContextCompat.RECEIVER_NOT_EXPORTED))
        onDispose {context.unregisterReceiver(receiver)}
    }
    if(percent>=0) {
        val tokens=LocalTokens.current
        val color=if(percent<=15 && !charging)tokens.error else if(charging)tokens.accentText else tokens.text
        Row(modifier.padding(horizontal=8.dp,vertical=4.dp).clearAndSetSemantics {contentDescription="Battery $percent percent${if(charging)", charging" else ""}"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.size(27.dp,16.dp)) {
                drawRoundRect(color,Offset(1.dp.toPx(),1.dp.toPx()),Size(22.dp.toPx(),14.dp.toPx()),CornerRadius(3.dp.toPx()),style=Stroke(1.5.dp.toPx()))
                drawRoundRect(color,Offset(24.dp.toPx(),5.dp.toPx()),Size(2.dp.toPx(),6.dp.toPx()),CornerRadius(1.dp.toPx()))
                if(percent>0)drawRoundRect(color,Offset(3.dp.toPx(),3.dp.toPx()),Size(18.dp.toPx()*percent/100,10.dp.toPx()),CornerRadius(1.dp.toPx()))
            }
            Text("$percent%${if(charging)" ⚡" else ""}",color=color,fontSize=12.sp,maxLines=1)
        }
    }
}
