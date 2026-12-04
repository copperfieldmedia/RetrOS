package org.retros.console.theme

import android.util.Xml
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import kotlin.math.*

data class StudioSpec(
    val enabled: Boolean=true,val density: Int=24,val sizeMin: Float=42f,val sizeMax: Float=126f,
    val opacity: Float=.14f,val colourMode: String="theme",val backgroundColor: String="#0C0F18",
    val palette: List<String> = listOf("#B9B2FF","#55D6B0","#8FC5FF"),val glow: Float=8f,
    val depth: Float=.6f,val vignette: Float=.35f,val gradientEnabled: Boolean=true,
    val pattern: String="drift",val speed: Float=.45f,val tilt: Float=12f,val fullRotation: Boolean=false,
    val spinSpeed: Float=3f,val avoidContent: Boolean=true,val contentFade: Float=.75f,val edgeBias: Float=.4f,
    val quality: String="balanced",val selectionMode: String="manual",
    val selectedPacks: List<String> = listOf("Nintendo Hardware","Controllers","Save and Load"),
    val mainPack: String="Nintendo Hardware",val mainWeight: Float=3f,val seed: Long=6401
) {
    fun json(): JSONObject=JSONObject().put("enabled",enabled).put("density",density).put("sizeMin",sizeMin).put("sizeMax",sizeMax)
        .put("opacity",opacity).put("colourMode",colourMode).put("backgroundColor",backgroundColor).put("palette",JSONArray(palette))
        .put("glow",glow).put("depth",depth).put("vignette",vignette).put("gradientEnabled",gradientEnabled)
        .put("pattern",pattern).put("speed",speed).put("tilt",tilt).put("fullRotation",fullRotation).put("spinSpeed",spinSpeed)
        .put("avoidContent",avoidContent).put("contentFade",contentFade).put("edgeBias",edgeBias).put("quality",quality)
        .put("selectionMode",selectionMode).put("selectedPacks",JSONArray(selectedPacks)).put("mainPack",mainPack).put("mainWeight",mainWeight).put("seed",seed)
    fun count(lowMemory: Boolean=false)=if(!enabled)0 else min(density,if(lowMemory || quality=="battery")12 else if(quality=="balanced")32 else 48)
    fun fps(lowMemory: Boolean=false)=if(lowMemory || quality=="battery")15 else if(quality=="high")60 else 30
    companion object {
        val motions=listOf("drift","diagonal","rise","orbit","bounce","static")
        fun parse(raw: JSONObject): StudioSpec {
            require(raw.toString().length<=16384)
            fun number(k: String,d: Float,min: Float,max: Float)=raw.optDouble(k,d.toDouble()).toFloat().also {require(it.isFinite() && it in min..max){"Invalid background $k."}}
            fun choice(k: String,d: String,choices: List<String>)=raw.optString(k,d).also {require(it in choices){"Invalid background $k."}}
            fun colour(s: String): String {require(s.matches(Regex("#[0-9a-fA-F]{6}")));return s.uppercase()}
            val defaults=StudioSpec();val array=raw.optJSONArray("selectedPacks") ?: JSONArray(defaults.selectedPacks)
            require(array.length()<=62);val packs=List(array.length()){array.getString(it)}.distinct();require(packs.all {it in StudioIcons.packs})
            val colours=raw.optJSONArray("palette") ?: JSONArray(defaults.palette);require(colours.length()==3)
            val min=number("sizeMin",42f,16f,220f);val max=number("sizeMax",126f,16f,220f);require(min<=max)
            val primary=raw.optString("mainPack",defaults.mainPack);require(primary.isEmpty() || primary in StudioIcons.packs)
            return StudioSpec(raw.optBoolean("enabled",true),number("density",24f,0f,64f).toInt(),min,max,
                number("opacity",.14f,0f,1f),choice("colourMode","theme",listOf("theme","classic","custom","cycle")),colour(raw.optString("backgroundColor",defaults.backgroundColor)),
                List(3){colour(colours.getString(it))},if(raw.optBoolean("glowEnabled",true))number("glow",8f,0f,35f) else 0f,
                number("depth",.6f,0f,1f),number("vignette",.35f,0f,1f),raw.optBoolean("gradientEnabled",true),choice("pattern","drift",motions),
                number("speed",.45f,0f,3f),number("tilt",12f,0f,45f),raw.optBoolean("fullRotation",false),number("spinSpeed",3f,0f,30f),
                raw.optBoolean("avoidContent",true),number("contentFade",.75f,0f,1f),number("edgeBias",.4f,0f,1f),choice("quality","balanced",listOf("battery","balanced","high")),
                choice("selectionMode","manual",listOf("manual","system","game")),packs,primary,number("mainWeight",3f,1f,10f),raw.optLong("seed",6401).also {require(it in 0..4294967295L)})
        }
    }
}

data class StudioContext(val system: String="",val game: String="")
object StudioContextState {@Volatile var value=StudioContext()}
data class StudioIcon(val id: String,val name: String,val pack: String,val category: String,val asset: String)
data class StudioPreset(val id: String,val name: String,val spec: StudioSpec)
object StudioIcons {
    private fun resource(name: String)=requireNotNull(javaClass.getResourceAsStream("/background-studio/$name"))
    val all: List<StudioIcon> by lazy {
        val items=resource("manifest.json").bufferedReader().use {JSONObject(it.readText()).getJSONArray("icons")}
        List(items.length()){i->val a=items.getJSONObject(i);StudioIcon(a.getString("id"),a.getString("name"),a.getString("pack"),a.getString("category"),a.getString("asset"))}
    }
    val packs by lazy {all.map {it.pack}.distinct()}
    private val suggested by lazy {resource("presets.json").bufferedReader().use {JSONObject(it.readText())}}
    val presets by lazy {suggested.getJSONArray("presets").let {a->List(a.length()){i->val p=a.getJSONObject(i);StudioPreset(p.getString("id"),p.getString("name"),StudioSpec.parse(p.getJSONObject("config")))}}}
    fun resolve(spec: StudioSpec,context: StudioContext): List<String> {
        if(spec.selectionMode=="manual")return spec.selectedPacks
        val system=org.retros.console.model.Systems.byId(context.system)
        val hardware=when(system.maker.uppercase()) {
            "NINTENDO"->"Nintendo Hardware";"SEGA"->"Sega Hardware";"SONY"->"PlayStation Hardware";"MICROSOFT"->"Xbox Hardware";"ATARI"->"Atari";"SNK"->"Neo Geo and SNK"
            else->if(context.system in setOf("pc","dos","amiga","c64","zxspectrum"))"Retro Computers" else "Other Classic Hardware"
        }
        if(context.system.isBlank())return spec.selectedPacks
        if(spec.selectionMode=="system")return listOf(hardware,"Controllers")
        fun normalized(s: String)=java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"),"").lowercase()
        val title=normalized(context.game);val games=suggested.getJSONObject("gameMap")
        val matches=games.keys().asSequence().filter {title.contains(normalized(it))}.sortedByDescending {it.length}.take(2).toList()
        return (listOf(hardware)+matches.flatMap {key->games.getJSONArray(key).let {a->List(a.length()){a.getString(it)}}}).distinct()
    }
    /** Select instances first. Only those SVGs are ever parsed or rasterised. */
    fun instances(spec: StudioSpec,context: StudioContext,lowMemory: Boolean=false): List<StudioIcon> {
        val selected=resolve(spec,context).toSet();val pool=all.filter {it.pack in selected}
        if(pool.isEmpty())return emptyList()
        val weighted=pool.flatMap {icon->List(if(icon.pack==spec.mainPack)spec.mainWeight.roundToInt() else 1){icon}}
        return List(spec.count(lowMemory)){i->weighted[(SymbolMotion.fraction((i+1)*.61803398875+spec.seed*.000013)*weighted.size).toInt().coerceAtMost(weighted.lastIndex)]}
    }
    private val cache=object: LinkedHashMap<String,ImageBitmap>(64,.75f,true) {}
    @Synchronized fun sprites(icons: List<StudioIcon>,glow: Float,quality: String): Map<String,ImageBitmap> {
        val pixels=if(quality=="battery")128 else 256;val level=(glow/35f*8).roundToInt().coerceIn(0,8)
        return icons.distinctBy {it.id}.associate {icon->
            val key="${icon.id}:$level:$pixels"
            val sprite=cache[key] ?: run {
                val paths=Path();var view=floatArrayOf(5f,-198f,194f,194f)
                resource(icon.asset).use {input->val xml=Xml.newPullParser();xml.setInput(input,"UTF-8")
                    while(xml.next()!=XmlPullParser.END_DOCUMENT)if(xml.eventType==XmlPullParser.START_TAG)when(xml.name) {
                        "svg"->view=xml.getAttributeValue(null,"viewBox").trim().split(Regex("[ ,]+")).map(String::toFloat).toFloatArray()
                        "path"->{
                            val path=PathParser().parsePathString(xml.getAttributeValue(null,"d")).toPath()
                            xml.getAttributeValue(null,"transform")?.let {transform->
                                val values=Regex("matrix\\(([^)]+)\\)").matchEntire(transform.trim())?.groupValues?.get(1)
                                    ?.split(Regex("[ ,]+")).orEmpty().map(String::toFloat)
                                require(values.size==6 && values.all {it.isFinite()}){"Unsupported bundled SVG transform"}
                                path.asAndroidPath().transform(android.graphics.Matrix().apply {setValues(floatArrayOf(values[0],values[2],values[4],values[1],values[3],values[5],0f,0f,1f))})
                            }
                            paths.addPath(path)
                        }
                    }
                }
                val bitmap=android.graphics.Bitmap.createBitmap(pixels,pixels,android.graphics.Bitmap.Config.ARGB_8888)
                val canvas=android.graphics.Canvas(bitmap);val scale=pixels/max(view[2],view[3]);canvas.translate((pixels-view[2]*scale)/2,(pixels-view[3]*scale)/2);canvas.scale(scale,scale);canvas.translate(-view[0],-view[1])
                val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {color=android.graphics.Color.WHITE;style=android.graphics.Paint.Style.STROKE;strokeCap=android.graphics.Paint.Cap.ROUND;strokeJoin=android.graphics.Paint.Join.ROUND}
                fun stroke(width: Float,alpha: Float){paint.strokeWidth=width;paint.alpha=(255*alpha).roundToInt();canvas.drawPath(paths.asAndroidPath(),paint)}
                if(level>0){stroke(4.08f+level*1.6f,.08f);stroke(4.08f+level*.7f,.2f)};stroke(4.08f,1f)
                bitmap.asImageBitmap().also {cache[key]=it;while(cache.size>64)cache.remove(cache.keys.first())}
            };icon.id to sprite
        }
    }
    @Synchronized internal fun cachedCount()=cache.size
}

internal fun DrawScope.drawStudio(spec: StudioSpec,theme: ThemeSpec,seconds: Float,icons: List<StudioIcon>,sprites: Map<String,ImageBitmap>) {
    drawRect(hexColor(spec.backgroundColor))
    if(spec.gradientEnabled)drawRect(Brush.radialGradient(listOf(hexColor(theme.accent).copy(alpha=.12f),Color.Transparent),Offset(size.width*.7f,size.height*.2f),size.width*.8f))
    if(!spec.enabled)return
    val time=if(spec.pattern=="static")0f else seconds*spec.speed
    icons.forEachIndexed {index,icon->
        val seed=spec.seed*.000013;val a=SymbolMotion.fraction(index*.61803398875+seed);val b=SymbolMotion.fraction(index*.41421356237+seed*.7)
        val layer=.65f+.35f*SymbolMotion.fraction(index*1.73)
        val extent=(spec.sizeMin+(spec.sizeMax-spec.sizeMin)*a)*(min(size.width,size.height)/800f).coerceAtLeast(.5f)*(1f-spec.depth*(1f-layer))
        val travel=time*.018f*layer
        var x: Float;var y: Float
        when(spec.pattern) {
            "diagonal"->{x=SymbolMotion.fraction((a+travel).toDouble());y=SymbolMotion.fraction((b+travel*.7f).toDouble())}
            "rise"->{x=a;y=SymbolMotion.fraction((b-travel).toDouble())}
            "orbit"->{x=.5f+cos(time*.08f+index)*(.15f+.32f*a);y=.5f+sin(time*.08f+index)*(.15f+.32f*b)}
            "bounce"->{x=SymbolMotion.reflect(a+travel);y=SymbolMotion.reflect(b+travel*.7f)}
            "static"->{x=a;y=b}
            else->{x=.5f-.5f*cos((a+travel)*2*PI.toFloat());y=.5f-.5f*cos((b+travel*.7f)*2*PI.toFloat())}
        }
        x+=((if(x<.5f)-1 else 1)*spec.edgeBias*.15f)*(1f-abs(x-.5f)*2)
        val margin=extent*.72f;val px=margin+(size.width-margin*2).coerceAtLeast(0f)*x;val py=margin+(size.height-margin*2).coerceAtLeast(0f)*y
        val central=(1f-abs(x-.5f)*2).coerceIn(0f,1f)*(1f-abs(y-.5f)*2).coerceIn(0f,1f)
        val alpha=spec.opacity*(1f-spec.depth*(1f-layer))*(if(spec.avoidContent)1f-spec.contentFade*central else 1f)
        val colour=when(spec.colourMode) {
            "custom"->hexColor(spec.palette[index%3]);"cycle"->Color.hsl((time*8+index*37)%360,.8f,.68f)
            "classic"->hexColor(when {icon.pack.contains("Nintendo")||icon.category=="Nintendo Series"->"#FF727A";icon.pack.contains("Sega")||icon.pack=="Sonic"->"#5CB9FF";icon.pack.contains("PlayStation")->"#AAB3FF";icon.pack.contains("Xbox")->"#77DC86";else->spec.palette[index%3]})
            else->lerp(hexColor(theme.accent),hexColor(theme.secondary),a)
        }
        val angle=if(spec.fullRotation)time*spec.spinSpeed*(if(index%2==0)1 else -1) else sin(time*.3f+index)*spec.tilt
        sprites[icon.id]?.let {sprite->withTransform({translate(px,py);rotate(angle,Offset.Zero)}) {
            drawImage(sprite,dstOffset=IntOffset((-extent/2).roundToInt(),(-extent/2).roundToInt()),dstSize=IntSize(extent.roundToInt().coerceAtLeast(1),extent.roundToInt().coerceAtLeast(1)),alpha=alpha,colorFilter=ColorFilter.tint(colour),filterQuality=FilterQuality.Low)
        }}
    }
    if(spec.vignette>0)drawRect(Brush.radialGradient(listOf(Color.Transparent,Color.Black.copy(alpha=spec.vignette*.75f)),center,size.maxDimension*.7f))
}
