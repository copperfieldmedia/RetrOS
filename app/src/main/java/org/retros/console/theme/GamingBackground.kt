package org.retros.console.theme

import android.util.Xml
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import kotlin.math.*

data class GamingSymbol(val id: String,val label: String,val category: String,val paths: List<Path>) {
    val outline=Path().apply {paths.forEach {addPath(it)}}
}
object GamingSymbols {
    private var spriteGlow=-1f
    private var cachedSprites=emptyMap<String,ImageBitmap>()
    private fun resource(name: String)=requireNotNull(javaClass.getResourceAsStream("/gaming-background/$name"))
    val all: List<GamingSymbol> by lazy {
        val catalog=resource("catalog.json").bufferedReader().use {JSONArray(it.readText())}
        List(catalog.length()) {index ->
            val item=catalog.getJSONObject(index);val id=item.getString("id")
            val paths=mutableListOf<Path>()
            resource("$id.svg").use {input ->
                val xml=Xml.newPullParser();xml.setInput(input,"UTF-8")
                while(xml.next()!=XmlPullParser.END_DOCUMENT) if(xml.eventType==XmlPullParser.START_TAG && xml.name=="path")
                    paths+=PathParser().parsePathString(xml.getAttributeValue(null,"d")).toPath()
            }
            GamingSymbol(id,item.getString("label"),item.getString("category"),paths)
        }
    }
    /** One bounded monochrome atlas set. Tint/rotation remain cheap GPU operations per frame. */
    @Synchronized fun sprites(glow: Float): Map<String,ImageBitmap> {
        val level=(glow.coerceIn(0f,1f)*32).roundToInt()/32f
        if(level==spriteGlow && cachedSprites.isNotEmpty())return cachedSprites
        val next=all.associate {symbol ->
            val bitmap=android.graphics.Bitmap.createBitmap(512,512,android.graphics.Bitmap.Config.ARGB_8888)
            val canvas=android.graphics.Canvas(bitmap)
            canvas.scale(512f/132f,512f/132f);canvas.translate(16f,16f)
            val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color=android.graphics.Color.WHITE;style=android.graphics.Paint.Style.STROKE
                strokeCap=android.graphics.Paint.Cap.ROUND;strokeJoin=android.graphics.Paint.Join.ROUND
            }
            fun stroke(width: Float,alpha: Float){paint.strokeWidth=width;paint.alpha=(alpha*255).roundToInt();canvas.drawPath(symbol.outline.asAndroidPath(),paint)}
            if(level>0f){stroke(12f*level+3f,.10f*level);stroke(6f*level+2.4f,.22f*level)}
            stroke(2.4f,1f)
            symbol.id to bitmap.asImageBitmap()
        }
        // Do not recycle images retained by a previous composition or an in-flight GPU frame.
        spriteGlow=level;cachedSprites=next;return next
    }
}

data class SymbolPose(val x: Float,val y: Float,val size: Float,val angle: Float)
object SymbolMotion {
    fun fraction(value: Double)=(value-floor(value)).toFloat()
    fun reflect(value: Float): Float {val p=((value%2f)+2f)%2f;return if(p<=1f)p else 2f-p}
    fun pose(index: Int,width: Float,height: Float,seconds: Float,spec: ThemeSpec): SymbolPose {
        val size=min(width,height)*(.08f+.16f*spec.symbolSize)*(.8f+.4f*fraction(index*1.73))
        // Rotated squares and the widest glow stay inside the viewport.
        val margin=size*.82f
        val sx=fraction(index*.61803398875+.11);val sy=fraction(index*.41421356237+.29)
        val rate=.045f
        val tx=seconds*rate*(.7f+fraction(index*.371))
        val ty=seconds*rate*(.6f+fraction(index*.527))
        val x=if(spec.symbolMotion=="float") (.5f-.5f*cos((sx+tx)*2f*PI.toFloat())) else reflect(sx+tx)
        val y=if(spec.symbolMotion=="float") (.5f-.5f*cos((sy+ty)*2f*PI.toFloat())) else reflect(sy+ty)
        return SymbolPose(margin+(width-2*margin).coerceAtLeast(0f)*x,margin+(height-2*margin).coerceAtLeast(0f)*y,size,
            sin(seconds*.15f+index*1.7f)*30f*spec.symbolRotation)
    }
}

internal class GamingIcons(spec: ThemeSpec,symbols: List<GamingSymbol>) {
    val available=if(spec.symbolSet=="mixed")symbols else symbols.filter {it.category==spec.symbolSet}
    val filters=if(available.isEmpty() || spec.symbolColors=="cycle")emptyList() else {
        val first=hexColor(if(spec.symbolColors=="custom")spec.symbolColor else spec.accent)
        val second=hexColor(if(spec.symbolColors=="custom")spec.symbolSecondary else spec.secondary)
        List(spec.symbolCount){ColorFilter.tint(lerp(first,second,SymbolMotion.fraction(it*.381966)))}
    }
}

internal fun DrawScope.drawGamingSymbols(spec: ThemeSpec,seconds: Float,icons: GamingIcons,sprites: Map<String,ImageBitmap>) {
    if(icons.available.isEmpty() || spec.symbolOpacity==0f || spec.intensity==0f)return
    repeat(spec.symbolCount) {index ->
        val pose=SymbolMotion.pose(index,size.width,size.height,seconds,spec)
        val tint=icons.filters.getOrNull(index) ?: ColorFilter.tint(Color.hsl((seconds*8f+index*37f)%360f,.8f,.68f))
        withTransform({translate(pose.x,pose.y);rotate(pose.angle,Offset.Zero);scale(pose.size/100f,pose.size/100f,Offset.Zero);translate(-50f,-50f)}) {
            val symbol=icons.available[index%icons.available.size]
            sprites[symbol.id]?.let {sprite->
                drawImage(sprite,dstOffset=IntOffset(-16,-16),dstSize=IntSize(132,132),colorFilter=tint,filterQuality=FilterQuality.Medium)
            }
        }
    }
}
