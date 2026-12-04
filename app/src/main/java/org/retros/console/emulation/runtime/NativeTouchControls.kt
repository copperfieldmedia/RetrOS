package org.retros.console.emulation.runtime

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

data class TouchFaceButton(val label: String,val bit: Int,val x: Float,val y: Float,val color: Long,val radius: Float=27f)

/** Positions within the right-hand cluster; IDs are the actual upstream Libretro bindings. */
object NativeTouchLayout {
    fun face(system: String): List<TouchFaceButton> = when(system) {
        "snes" -> listOf(TouchFaceButton("B",0,0f,38f,0xFFE8BC35),TouchFaceButton("A",8,42f,0f,0xFFCF4D59),TouchFaceButton("Y",1,-42f,0f,0xFF419B70),TouchFaceButton("X",9,0f,-38f,0xFF487EC8))
        "megadrive","genesis","md" -> listOf(TouchFaceButton("A",0,-49f,24f,0xFF50515C),TouchFaceButton("B",8,0f,14f,0xFF50515C),TouchFaceButton("C",11,49f,4f,0xFF50515C),TouchFaceButton("X",1,-49f,-31f,0xFF81828B,21f),TouchFaceButton("Y",9,0f,-41f,0xFF81828B,21f),TouchFaceButton("Z",10,49f,-51f,0xFF81828B,21f))
        "nds" -> listOf(TouchFaceButton("B",0,0f,38f,0xFF686B77),TouchFaceButton("A",8,42f,0f,0xFF686B77),TouchFaceButton("Y",1,-42f,0f,0xFF686B77),TouchFaceButton("X",9,0f,-38f,0xFF686B77))
        "dreamcast" -> listOf(TouchFaceButton("A",0,0f,38f,0xFFD65454),TouchFaceButton("B",8,42f,0f,0xFF4C83C8),TouchFaceButton("X",1,-42f,0f,0xFFC4982B),TouchFaceButton("Y",9,0f,-38f,0xFF48976D))
        "mastersystem","gamegear","sg-1000" -> listOf(TouchFaceButton("1",0,-32f,19f,0xFF434954,31f),TouchFaceButton("2",8,35f,-12f,0xFF434954,31f))
        "wii-classic","wiiu","switch","n3ds" -> face("nds")
        "wii-sideways" -> listOf(TouchFaceButton("2",8,30f,24f,0xFF718AAB,31f),TouchFaceButton("1",0,-32f,36f,0xFF718AAB,31f),TouchFaceButton("A",9,-28f,-35f,0xFF636F84,22f),TouchFaceButton("B",1,28f,-35f,0xFF636F84,22f))
        "wii","wii-remote" -> listOf(TouchFaceButton("A",8,-7f,-20f,0xFF718AAB,34f),TouchFaceButton("B",0,52f,-28f,0xFF636F84,23f),TouchFaceButton("1",9,-29f,43f,0xFF636F84,23f),TouchFaceButton("2",1,27f,43f,0xFF636F84,23f))
        "psp","psx","ps1","ps2" -> listOf(TouchFaceButton("×",0,0f,38f,0xFF5B8FD8),TouchFaceButton("○",8,42f,0f,0xFFE1757D),TouchFaceButton("□",1,-42f,0f,0xFFD28BBE),TouchFaceButton("△",9,0f,-38f,0xFF77C6AC))
        "atari2600" -> listOf(TouchFaceButton("FIRE",0,0f,0f,0xFFBD343B,37f))
        "atari7800" -> listOf(TouchFaceButton("1",0,-32f,19f,0xFFBC353F,31f),TouchFaceButton("2",8,35f,-16f,0xFFBC353F,31f))
        "ngp" -> listOf(TouchFaceButton("A",0,-32f,19f,0xFF4B515F,31f),TouchFaceButton("B",8,35f,-16f,0xFF4B515F,31f))
        "neogeo" -> listOf(TouchFaceButton("A",0,-51f,30f,0xFFD65359,25f),TouchFaceButton("B",8,2f,8f,0xFFE2BE44,25f),TouchFaceButton("C",1,53f,-12f,0xFF55A979,25f),TouchFaceButton("D",9,16f,-65f,0xFF5D8BC9,25f))
        "arcade" -> listOf(TouchFaceButton("1",0,-50f,-28f,0xFFCF4D59,23f),TouchFaceButton("2",8,0f,-28f,0xFF487EC8,23f),TouchFaceButton("3",1,50f,-28f,0xFFE8BC35,23f),TouchFaceButton("4",9,-50f,28f,0xFFCF4D59,23f),TouchFaceButton("5",10,0f,28f,0xFF487EC8,23f),TouchFaceButton("6",11,50f,28f,0xFFE8BC35,23f))
        "gamecube","gc" -> listOf(TouchFaceButton("A",8,0f,0f,0xFF53B79E,34f),TouchFaceButton("B",0,-49f,34f,0xFFD85B62,23f),TouchFaceButton("X",9,53f,-8f,0xFFC2C3D2,23f),TouchFaceButton("Y",1,0f,-57f,0xFFC2C3D2,23f))
        "n64" -> listOf(TouchFaceButton("A",0,-28f,29f,0xFF4B81CE),TouchFaceButton("B",1,-59f,-21f,0xFF52A66D),TouchFaceButton("C↑",-1,31f,-49f,0xFFE8C34C,19f),TouchFaceButton("C↓",-2,31f,15f,0xFFE8C34C,19f),TouchFaceButton("C←",-3,0f,-17f,0xFFE8C34C,19f),TouchFaceButton("C→",-4,62f,-17f,0xFFE8C34C,19f))
        else -> {
            val color=when(system){"nes"->0xFFCC4350;"gba"->0xFF7775B6;else->0xFFA73F69}
            listOf(TouchFaceButton("B",0,-32f,19f,color,31f),TouchFaceButton("A",8,35f,-16f,color,31f))
        }
    }
    fun shoulders(system: String,n64Alternate: Boolean=false): List<Pair<String,Int>> = when(system){"switch","n3ds","wiiu"->listOf("L" to 10,"R" to 11,"ZL" to 12,"ZR" to 13);"ps2"->shoulders("psx");"atari2600"->listOf("Diff L A" to 10,"Diff R A" to 11,"Diff L B" to 12,"Diff R B" to 13);"atari7800"->listOf("Reset" to 9);"dreamcast"->listOf("L" to 12,"R" to 13);"nds"->listOf("L" to 10,"R" to 11);"wii"->listOf("C" to 10,"Z" to 12,"Shake" to 14,"Centre" to 15);"wii-remote"->listOf("Shake" to 14,"Centre" to 15);"wii-sideways"->listOf("Shake" to 14);"wii-classic"->listOf("L" to 10,"R" to 11,"ZL" to 12,"ZR" to 13);"gba","snes","psp"->listOf("L" to 10,"R" to 11);"psx","ps1"->listOf("L1" to 10,"R1" to 11,"L2" to 12,"R2" to 13);"n64"->if(n64Alternate)listOf("L" to 2,"R" to 13,"Z" to 12) else listOf("L" to 10,"R" to 11,"Z" to 12);"gamecube","gc"->listOf("L" to 10,"R" to 11,"Z" to 13);else->emptyList()}
    fun utilities(system: String)=when(system){"n3ds"->listOf("Swap" to 14,"Stylus" to 15);"nds"->listOf("Mic" to 14,"Lid" to -5,"Swap" to 15);"atari2600"->listOf("Colour" to 14,"B/W" to 15);else->emptyList()}
    fun analog(system: String)=system in setOf("n3ds","wiiu","switch","n64","psx","ps1","ps2","gc","gamecube","psp","dreamcast","wii","wii-remote","wii-sideways","wii-classic")
    fun stick(dx: Float,dy: Float): Pair<Float,Float> {
        if(!dx.isFinite() || !dy.isFinite())return 0f to 0f
        val length=kotlin.math.sqrt(dx*dx+dy*dy).coerceAtLeast(1f)
        return dx/length to dy/length
    }
    fun direction(dx: Float,dy: Float): Int {
        if(!dx.isFinite() || !dy.isFinite() || abs(dx)>1 || abs(dy)>1)return 0
        var mask=0
        if(dx<-.24f)mask=mask or (1 shl 6)
        if(dx>.24f)mask=mask or (1 shl 7)
        if(dy<-.24f)mask=mask or (1 shl 4)
        if(dy>.24f)mask=mask or (1 shl 5)
        return mask
    }
}

/** Tracks every finger together; sliding across the D-pad supports diagonals and never sticks. */
@Composable fun NativeTouchControls(system: String,modifier: Modifier=Modifier,n64Alternate: Boolean=false,passThroughUnused: Boolean=false,onAnalog: (Float,Float,Float,Float)->Unit={_,_,_,_->},onMask: (Int)->Unit) {
    val send by rememberUpdatedState(onMask)
    val sendAnalog by rememberUpdatedState(onAnalog)
    var pressed by remember(system) {mutableIntStateOf(0)}
    var sticks by remember(system){mutableStateOf(listOf(Offset.Zero,Offset.Zero))}
    var pressedC by remember(system){mutableStateOf(emptySet<Int>())}
    DisposableEffect(system) {onDispose {send(0);sendAnalog(0f,0f,0f,0f)}}
    val faces=remember(system){NativeTouchLayout.face(system)}
    val shoulders=remember(system,n64Alternate){NativeTouchLayout.shoulders(system,n64Alternate)}
    val paint=remember {android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {textAlign=android.graphics.Paint.Align.CENTER;typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.BOLD)}}
    BoxWithConstraints(modifier) {
        val density=LocalDensity.current
        val width=with(density){maxWidth.toPx()};val height=with(density){maxHeight.toPx()}
        val analog=NativeTouchLayout.analog(system)
        val unit=minOf(with(density){1.dp.toPx()},width/(if(analog || system=="nds")640f else 400f),height/220f)
        val left=Offset((if(analog)57f else 78f)*unit,height-(if(analog)72f else 105f)*unit);val right=Offset(width-91f*unit,height-102f*unit)
        val dpadScale=if(analog).7f else 1f
        val stickCenters=if(!analog)emptyList() else if(system in setOf("n64","psp","dreamcast"))listOf(Offset(171*unit,height-115*unit)) else listOf(Offset(171*unit,height-115*unit),Offset(width-220*unit,height-66*unit))
        val activeSticks=if(system in setOf("wii-remote","wii-sideways"))setOf(1) else stickCenters.indices.toSet()
        data class Button(val label: String,val bit: Int,val center: Offset,val radius: Float,val color: Color,val pill: Boolean=false,val shape: Offset=Offset(1f,1f))
        val controls=remember(system,width,height,n64Alternate) {
            faces.map {Button(it.label,it.bit,right+Offset(it.x*unit,it.y*unit),it.radius*unit,Color(it.color),shape=if(system in setOf("gc","gamecube"))when(it.label){"X"->Offset(.75f,1.25f);"Y"->Offset(1.25f,.75f);else->Offset(1f,1f)}else Offset(1f,1f))} +
                (if(system in setOf("n64","gc","gamecube","dreamcast","ngp"))emptyList() else listOf(Button(if(system.startsWith("wii") || system=="switch")"−" else if(system in setOf("mastersystem","gamegear","sg-1000"))"RESET" else if(system in setOf("megadrive","genesis","md"))"MODE" else if(system in setOf("neogeo","arcade"))"COIN" else "SELECT",2,Offset(width/2-32*unit,height-23*unit),25*unit,Color(0xFF686876),true))) +
                listOf(Button(if(system.startsWith("wii") || system=="switch")"+" else when(system){"atari2600"->"RESET";"atari7800","mastersystem","sg-1000"->"PAUSE";"ngp"->"OPTION";else->"START"},3,Offset(width/2+(if(system in setOf("n64","gc","gamecube","dreamcast","ngp"))0 else 32)*unit,height-23*unit),25*unit,Color(0xFF686876),true)) +
                shoulders.mapIndexed {i,(label,bit)->Button(label,bit,Offset(if(i%2==0 && !(system in setOf("gc","gamecube") && label=="Z"))50*unit else width-50*unit,24*unit+(i/2)*39*unit),34*unit,if(system in setOf("gc","gamecube") && label=="Z")Color(0xFF7775B6) else Color(0xFF777787),true)} +
                NativeTouchLayout.utilities(system).mapIndexed {i,(label,bit)->Button(label,bit,Offset(width/2+(i-1)*88*unit,height-67*unit),34*unit,Color(0xFF777787),true)} +
                (if(system.startsWith("wii") && system!="wiiu")listOf(Button("HOME",if(system=="wii-classic")14 else 11,Offset(width/2,height-65*unit),30*unit,Color(0xFF686876),true)) else emptyList()) +
                (if(system in setOf("switch","wiiu","psx","ps1","ps2"))listOf(Button("L3",14,Offset(171*unit,height-30*unit),24*unit,Color(0xFF686876),true),Button("R3",15,Offset(width-220*unit,height-139*unit),24*unit,Color(0xFF686876),true)) else emptyList())
        }
        Canvas(Modifier.fillMaxSize().pointerInput(system,width,height,n64Alternate,passThroughUnused) {
            val owners=mutableMapOf<androidx.compose.ui.input.pointer.PointerId,Int>()
            val stylusPointers=mutableSetOf<androidx.compose.ui.input.pointer.PointerId>()
            try {awaitPointerEventScope {while(true) {
                val event=awaitPointerEvent();var mask=0
                val positions=mutableListOf(Offset.Zero,Offset.Zero);val cKeys=mutableSetOf<Int>()
                val downs=event.changes.filter {it.pressed}.map {it.id}.toSet()
                owners.keys.retainAll(downs)
                stylusPointers.retainAll(downs)
                event.changes.filter {it.pressed}.forEach {pointer ->
                    if(pointer.id in stylusPointers)return@forEach
                    val p=pointer.position;val d=p-left
                    if(!pointer.previousPressed)stickCenters.indices.firstOrNull {it in activeSticks && (p-stickCenters[it]).getDistance()<=52*unit && it !in owners.values}?.let {owners[pointer.id]=it}
                    val stick=owners[pointer.id]
                    var hitControl=stick!=null
                    if(stick!=null) {
                        val delta=(p-stickCenters[stick])/(43*unit)
                        val value=NativeTouchLayout.stick(delta.x,delta.y);positions[stick]=Offset(value.first,value.second)
                    } else {
                        val direction=NativeTouchLayout.direction(d.x/(60*unit*dpadScale),d.y/(60*unit*dpadScale))
                        mask=mask or direction
                        hitControl=direction!=0
                        controls.forEach {b->val delta=p-b.center;val hit=if(b.pill)abs(delta.x)<=b.radius && abs(delta.y)<=18*unit else Offset(delta.x/b.shape.x,delta.y/b.shape.y).getDistance()<=b.radius+4*unit;if(hit){hitControl=true;if(b.bit>=0)mask=mask or (1 shl b.bit) else if(system=="nds" && b.bit==-5)mask=mask or (1 shl 12) or (1 shl 1) else cKeys+=b.bit}}
                    }
                    if(passThroughUnused && !pointer.previousPressed && !hitControl)stylusPointers+=pointer.id
                    else pointer.consume()
                }
                if(system=="n64")positions[1]=Offset((if(-4 in cKeys)1f else 0f)-(if(-3 in cKeys)1f else 0f),(if(-2 in cKeys)1f else 0f)-(if(-1 in cKeys)1f else 0f))
                sticks=positions;pressedC=cKeys;pressed=mask;send(mask);sendAnalog(positions[0].x,positions[0].y,positions[1].x,positions[1].y)
            }}} finally {pressed=0;sticks=listOf(Offset.Zero,Offset.Zero);pressedC=emptySet();send(0);sendAnalog(0f,0f,0f,0f)}
        }) {
            fun caption(text: String,center: Offset,color: Color=Color.White,size: Float=17f) {
                paint.color=color.toArgb();paint.textSize=size*unit
                drawContext.canvas.nativeCanvas.drawText(text,center.x,center.y-(paint.ascent()+paint.descent())/2,paint)
            }
            val base=Color(0xD9363943)
            val du=unit*dpadScale
            drawRoundRect(base,left-Offset(59*du,22*du),Size(118*du,44*du),CornerRadius(10*du))
            drawRoundRect(base,left-Offset(22*du,59*du),Size(44*du,118*du),CornerRadius(10*du))
            listOf(Triple("↑",4,Offset(0f,-39f)),Triple("↓",5,Offset(0f,39f)),Triple("←",6,Offset(-39f,0f)),Triple("→",7,Offset(39f,0f))).forEach {(label,bit,delta)->
                val center=left+delta*du
                if(pressed and (1 shl bit)!=0)drawCircle(Color.White.copy(alpha=.3f),20*du,center)
                caption(label,center,size=17*dpadScale)
            }
            stickCenters.forEachIndexed {i,center->
                if(i !in activeSticks)return@forEachIndexed
                val color=if(i==1 && system in setOf("gc","gamecube"))Color(0xFFE8C34C) else Color(0xFF999CA9)
                drawCircle(base,52*unit,center);drawCircle(color.copy(alpha=.4f),49*unit,center,style=Stroke(2*unit))
                val knob=center+sticks[i]*32f*unit
                drawCircle(color.copy(alpha=.85f),24*unit,knob);drawCircle(Color.White.copy(alpha=.25f),19*unit,knob,style=Stroke(2*unit))
                if(i==1 && system in setOf("gc","gamecube"))caption("C",knob,Color(0xFF282834))
            }
            controls.forEach {b ->
                val active=if(system=="nds" && b.bit==-5)pressed and ((1 shl 12) or (1 shl 1))==((1 shl 12) or (1 shl 1)) else if(b.bit<0)b.bit in pressedC else pressed and (1 shl b.bit)!=0
                if(b.pill) {
                    drawRoundRect(b.color.copy(alpha=if(active)1f else .82f),b.center-Offset(b.radius,16*unit),Size(b.radius*2,32*unit),CornerRadius(16*unit))
                    if(active)drawRoundRect(Color.White,b.center-Offset(b.radius,16*unit),Size(b.radius*2,32*unit),CornerRadius(16*unit),style=Stroke(2*unit))
                } else {
                    val extent=Offset(b.radius*b.shape.x,b.radius*b.shape.y)
                    drawOval(b.color.copy(alpha=if(active)1f else .8f),b.center-extent,Size(extent.x*2,extent.y*2))
                    drawOval(Color.White.copy(alpha=if(active).95f else .25f),b.center-extent,Size(extent.x*2,extent.y*2),style=Stroke((if(active)3 else 1)*unit))
                }
                caption(b.label,b.center,Color.White,if(b.pill)11f else 20f)
            }
        }
    }
}
