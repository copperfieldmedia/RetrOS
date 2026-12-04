package org.retros.console.frontend

import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.retros.console.input.*
import org.retros.console.theme.*
import kotlin.math.abs

@Composable fun ControllerBindingWizard(onClose: ()->Unit,onSaved: ()->Unit={}) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val steps=NativeControllerProfiles.controls
    var index by remember {mutableIntStateOf(-1)}
    var device by remember {mutableStateOf<InputDevice?>(null)}
    val bindings=remember {mutableStateMapOf<String,PadBinding>()}
    var feedback by remember {mutableStateOf("Use the controller you want to configure.")}
    var neutral by remember {mutableStateOf(true)}
    var saving by remember {mutableStateOf(false)}
    val resting=remember {mutableMapOf<Int,Float>()}
    val current by rememberUpdatedState(index)
    fun accept(input: PadBinding,source: InputDevice) {
        if(current !in steps.indices || (device!=null && NativeControllerProfiles.identity(source)!=NativeControllerProfiles.identity(device!!)))return
        if(device==null)device=source
        if(input in bindings.values) {feedback="That input is already assigned. Use a different input or skip this control.";return}
        bindings[steps[current].id]=input;index++;neutral=false;feedback="Release the controls before continuing."
    }
    DisposableEffect(index>=steps.size) {
        var skippedKey: Int?=null
        var skipJob: Job?=null
        val held=mutableSetOf<Int>()
        if(index<steps.size) {
        NativePadCapture.key={event->
            val source=event.device!!
            val same=device==null || NativeControllerProfiles.identity(source)==NativeControllerProfiles.identity(device!!)
            if(same) {
                if(device==null)device=source
                if(event.action==KeyEvent.ACTION_DOWN && held.add(event.keyCode) && event.keyCode==KeyEvent.KEYCODE_BUTTON_START && current in steps.indices) {
                    skipJob=scope.launch {delay(1200);if(event.keyCode in held && current in steps.indices){index++;neutral=false;skippedKey=event.keyCode}}
                }
                if(event.action==KeyEvent.ACTION_UP && held.remove(event.keyCode)) {
                    if(event.keyCode==KeyEvent.KEYCODE_BUTTON_START){skipJob?.cancel();skipJob=null}
                    if(current<0){index=0;neutral=true;feedback="Ready for the first control."}
                    else if(event.keyCode==skippedKey){skippedKey=null;neutral=true}
                    else if(current in steps.indices && event.keyCode !in setOf(KeyEvent.KEYCODE_HOME,KeyEvent.KEYCODE_POWER,KeyEvent.KEYCODE_BACK)) {
                        accept(PadBinding(key=event.keyCode),source);neutral=true
                    }
                }
            }
        }
        NativePadCapture.motion={event ->
            val samples=NativeControllerProfiles.axes.map {it to NativeControllerProfiles.value(event,it)}
            val source=event.device!!
            if(device==null || NativeControllerProfiles.identity(source)==NativeControllerProfiles.identity(device!!)) {
                if(device==null)device=source
                if(current<0){resting.putAll(samples);feedback="Release both sticks and triggers, then press and release a button to begin."}
                else {
                    val changes=samples.map {(axis,value)->axis to (value-(resting[axis] ?: 0f))}
                    if(changes.all {abs(it.second)<.3f}) {neutral=true;feedback="Ready for the next control."}
                    else if(neutral && current in steps.indices) changes.maxByOrNull {abs(it.second)}?.takeIf {abs(it.second)>.7f}?.let {(axis,value)->accept(PadBinding(axis=axis,sign=if(value<0)-1 else 1,center=resting[axis] ?: 0f),source)}
                }
            }
        }
        }
        onDispose {skipJob?.cancel();held.clear();NativePadCapture.key=null;NativePadCapture.motion=null}
    }
    ConsoleDialog(onDismissRequest=onClose,title={Text("Controller setup")},text={
        Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text(device?.name ?: "Connect a controller")
            LinearProgressIndicator(progress={index.coerceAtLeast(0).toFloat()/steps.size},modifier=Modifier.fillMaxWidth())
            if(index<0) {
                Text("Calibrate",style=MaterialTheme.typography.headlineSmall)
                Text("Move both sticks and squeeze both triggers, then release everything. Press and release any controller button to begin.")
                Text(feedback,color=LocalTokens.current.muted)
            }else if(index<steps.size) {
                Text("${index+1} / ${steps.size}",color=LocalTokens.current.muted)
                Text(steps[index].label,style=MaterialTheme.typography.headlineSmall)
                Text("Press and release the button, or move the requested stick direction.")
                Text("Hold Start / Menu to skip an unavailable control. Android Back cancels.",color=LocalTokens.current.muted)
                Text(feedback,color=LocalTokens.current.muted)
            } else {Text("${bindings.size} controls mapped");Text("This profile will be recognized automatically by every built-in core. Missing controls stay unassigned. Android may reserve Home and other system buttons.");if(!saving && feedback.startsWith("The profile"))Text(feedback,color=LocalTokens.current.error)}
        }
    },confirmButton={
        if(index<0)ConsoleButton("Begin",{index=0;neutral=true},enabled=device!=null)
        else if(index<steps.size)ConsoleButton("Skip",{index++;neutral=false},enabled=!saving)
        else ConsoleButton("Save profile",{
            val target=device ?: return@ConsoleButton
            saving=true
            scope.launch {
                runCatching {withContext(Dispatchers.IO){NativeControllerProfiles.save(context,target,NativeControllerProfile(target.name.take(200),bindings.toMap()))}}
                    .onSuccess {onSaved();onClose()}.onFailure {feedback="The profile could not be saved. Try again.";saving=false}
            }
        },enabled=device!=null && bindings.isNotEmpty() && !saving,primary=true)
    },dismissButton={Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        if(index>0)ConsoleButton("Previous",{index--;bindings.remove(steps[index].id);neutral=false},enabled=!saving)
        ConsoleButton("Cancel",onClose,enabled=!saving)
    }})
}
