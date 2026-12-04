package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import org.retros.console.AppViewModel
import org.retros.console.input.ControllerBindings
import org.retros.console.theme.ConsoleButton

@Composable internal fun CaptureBindings(vm:AppViewModel,values:Map<String,String>) {
    val names=mapOf("capture_screenshot" to "Screenshot","capture_video" to "Start / stop video")
    var editing by remember {mutableStateOf("")}
    var first by remember {mutableIntStateOf(-1)}
    val defaults=mapOf("capture_screenshot" to "109,103","capture_video" to "109,105")
    fun value(key:String)=values[key] ?: defaults.getValue(key)
    names.forEach {(key,label)->
        val codes=value(key).split(',').mapNotNull(String::toIntOrNull)
        ConsoleButton("$label · "+if(codes.isEmpty())"Off" else codes.joinToString(" + ",transform=ControllerBindings::label),{editing=key;first=-1})
    }
    if(editing.isNotEmpty())SelectionDialog(if(first<0)"First button" else "Second button",
        (if(first<0)listOf("off" to "Turn off") else emptyList())+ControllerBindings.buttons.filter {it!=first}.map{it.toString() to ControllerBindings.label(it)},"",{id->
            if(id=="off"){vm.option(editing,"off");editing=""}
            else if(first<0)first=id.toInt() else{
                val keys=setOf(first,id.toInt());val other=names.keys.first {it!=editing}
                if(keys==ControllerBindings.config.value.combo || value(other).split(',').mapNotNull(String::toIntOrNull).toSet()==keys)vm.notify("Choose a different combination. This one is in use.")
                else{vm.option(editing,keys.sorted().joinToString(","));editing=""}
            }
        },{editing=""})
}
