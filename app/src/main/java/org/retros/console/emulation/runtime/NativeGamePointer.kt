package org.retros.console.emulation.runtime

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Coordinates cover exactly the displayed core image. melonDS transforms them into its selected screen layout. */
@Composable internal fun NativeGamePointer(system: String,modifier: Modifier,onPointer: (Float,Float,Boolean,Boolean)->Unit) {
    val send by rememberUpdatedState(onPointer)
    DisposableEffect(system){onDispose {send(0f,0f,false,false)}}
    Box(modifier.semantics {contentDescription=when(system){"nds"->"DS touchscreen";"n3ds"->"3DS touchscreen";"wiiu"->"Wii U GamePad touchscreen";else->"Wii pointer"}}.pointerInput(system) {
        var x=0f;var y=0f
        try {awaitPointerEventScope {while(true) {
            val event=awaitPointerEvent()
            val pointer=event.changes.firstOrNull {it.pressed && !it.isConsumed}
            if(pointer!=null) {
                x=(pointer.position.x/size.width.coerceAtLeast(1)*2-1).coerceIn(-1f,1f)
                y=(pointer.position.y/size.height.coerceAtLeast(1)*2-1).coerceIn(-1f,1f)
                send(x,y,true,pointer.type==androidx.compose.ui.input.pointer.PointerType.Mouse);pointer.consume()
            } else send(x,y,false,false)
        }}} finally {send(x,y,false,false)}
    })
}
