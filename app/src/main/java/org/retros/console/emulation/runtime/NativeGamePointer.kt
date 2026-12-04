package org.retros.console.emulation.runtime

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect

/** Let real touch-control hits take priority while keeping the rest of the game image touchable. */
@Composable internal fun Modifier.threeDsPointer(viewport: IntRect, onPointer: (Float,Float,Boolean,Boolean)->Unit): Modifier {
    val send by rememberUpdatedState(onPointer)
    return pointerInput(viewport) {
        var tracking: PointerId? = null
        var x = 0f
        var y = 0f
        try {
            awaitPointerEventScope {
                while (true) {
                    val changes = awaitPointerEvent(PointerEventPass.Final).changes
                    if (tracking == null) {
                        tracking = changes.firstOrNull { p ->
                            p.pressed && !p.previousPressed && !p.isConsumed &&
                                p.position.x >= viewport.left && p.position.x < viewport.right &&
                                p.position.y >= viewport.top && p.position.y < viewport.bottom
                        }?.id
                    }
                    val pointer = changes.firstOrNull { it.id == tracking } ?: continue
                    x = ((pointer.position.x - viewport.left) * 2 / viewport.width.coerceAtLeast(1) - 1).coerceIn(-1f,1f)
                    y = ((pointer.position.y - viewport.top) * 2 / viewport.height.coerceAtLeast(1) - 1).coerceIn(-1f,1f)
                    send(x, y, pointer.pressed, pointer.type == PointerType.Mouse)
                    if (!pointer.pressed) tracking = null
                }
            }
        } finally { send(x, y, false, false) }
    }
}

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
