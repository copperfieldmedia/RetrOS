package org.retros.console.emulation.shaders

import kotlin.math.round

private val identifier = Regex("[A-Za-z_][A-Za-z_0-9]{0,63}")

/** One field in a layered host profile keeps parameters attached to the preset they describe. */
class ShaderSelection(val id: String = "off", values: Map<String, Float> = emptyMap()) {
    val parameters = values.toSortedMap().toMap()
    init {
        require(id.matches(Regex("[a-z0-9][a-z0-9.-]{0,79}")) && parameters.size <= 40)
        require(parameters.all { (key, value) -> identifier.matches(key) && value.isFinite() })
        require(id != "off" || parameters.isEmpty())
    }
    fun encode() = (listOf(id) + parameters.map { (key,value) -> "$key=$value" }).joinToString(";")
    override fun equals(other: Any?) = other is ShaderSelection && id == other.id && parameters == other.parameters
    override fun hashCode() = 31 * id.hashCode() + parameters.hashCode()
    companion object {
        fun parse(text: String): ShaderSelection {
            require(text.length <= 4096)
            val parts = text.split(';')
            val values = parts.drop(1).associate { entry ->
                val pair = entry.split('=',limit=2)
                require(pair.size == 2)
                pair[0] to pair[1].toFloat()
            }
            require(values.size == parts.size - 1)
            return ShaderSelection(parts.first(), values)
        }
    }
}

internal data class ShaderParameter(val key: String, val label: String, val initial: Float, val min: Float, val max: Float, val step: Float) {
    fun clamp(value: Float): Float = (min + round((value.coerceIn(min,max) - min) / step) * step).coerceIn(min,max)
}
internal enum class ScaleBase { SOURCE, VIEWPORT, ABSOLUTE }
internal data class PassScale(val base: ScaleBase, val factor: Float) {
    fun pixels(input: Int, viewport: Int) = round(when(base) {
        ScaleBase.SOURCE -> input * factor
        ScaleBase.VIEWPORT -> viewport * factor
        ScaleBase.ABSOLUTE -> factor
    }).toInt().coerceAtLeast(1)
}
internal data class ShaderPass(val source: String, val file: String, val linear: Boolean, val wrap: String,
    val x: PassScale, val y: PassScale, val alias: String, val frameMod: Int, val mipmap: Boolean,
    val floating: Boolean, val srgb: Boolean, val slang: SlangSource? = null) {
    val names = listOfNotNull(alias.takeIf(String::isNotEmpty),slang?.name).distinct()
}
internal data class ShaderLut(val name: String,val bytes: ByteArray,val linear: Boolean,val wrap: String,val mipmap: Boolean)
internal data class ShaderPreset(val passes: List<ShaderPass>,val parameters: List<ShaderParameter>,val luts: List<ShaderLut>,
    val feedbackPass: Int = -1) {
    val isSlang = passes.first().slang != null
}

internal object ShaderPresetReader {
    private data class Value(val text: String, val owner: String)
    private val pragma = Regex("""^\s*#pragma\s+parameter\s+(\w+)\s+"([^"]+)"\s+([^\s]+)\s+([^\s]+)\s+([^\s]+)(?:\s+([+\-.\deE]+))?.*$""")
    private val include = Regex("""^\s*#\s*(include|pragma\s+include_optional)\s+"([^"]+)"\s*(?://.*)?$""")
    private val reference = Regex("""^\s*#reference\s+"([^"]+)"\s*(?:#.*)?$""")
    private val wraps = setOf("clamp_to_edge","clamp_to_border","repeat","mirrored_repeat")
    fun path(owner: String, relative: String): String {
        val raw = relative.replace('\\','/')
        require(raw.isNotBlank() && !raw.startsWith('/') && ':' !in raw && !raw.any { it.code < 32 }) { "Preset contains an invalid file path." }
        val parts = owner.substringBeforeLast('/', "").split('/').filter(String::isNotEmpty).toMutableList()
        for (part in raw.split('/')) when(part) {
            "", "." -> Unit
            ".." -> { require(parts.isNotEmpty()) { "A shader file is outside this pack." }; parts.removeAt(parts.lastIndex) }
            else -> parts.add(part)
        }
        return parts.joinToString("/").also { require(it.isNotBlank() && it.length <= 512) }
    }

    fun read(entry: String, bytes: (String) -> ByteArray): ShaderPreset {
        val slang = entry.endsWith(".slangp",true)
        require(slang || entry.endsWith(".glslp",true)) { "Choose a GLSL or Slang preset." }
        var chars = 0
        fun text(file: String): String {
            val data=bytes(file)
            require(data.size <= 512*1024) { "Shader source exceeds 512 KiB." }
            chars += data.size
            require(chars <= 4*1024*1024) { "Preset source is too large." }
            return data.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        }
        val fields=linkedMapOf<String,Value>()
        fun config(file: String, parents: Set<String>) {
            require(file !in parents && parents.size < 12) { "Cyclic or deeply nested preset reference." }
            val lines=text(file).lines()
            for (line in lines) reference.matchEntire(line)?.let { config(path(file,it.groupValues[1]),parents+file) }
            for (raw in lines) {
                val line=raw.trim()
                if(line.isEmpty() || line.startsWith('#') || line.startsWith("//")) continue
                val pair=line.split('=',limit=2)
                require(pair.size==2) { "Invalid preset entry in $file." }
                val token=pair[1].trim()
                val value=if(token.startsWith('"'))token.drop(1).substringBefore('"') else token.substringBefore('#').trim()
                fields[pair[0].trim()]=Value(value,file)
            }
        }
        config(entry, emptySet())
        fun get(key: String, fallback: String="") = fields[key]?.text ?: fallback
        fun flag(key: String, fallback: Boolean=false): Boolean = when(get(key,fallback.toString()).lowercase()) {
            "true","1" -> true; "false","0" -> false; else -> error("Invalid boolean for $key.")
        }
        fun resource(key: String): String {
            val v=fields[key] ?: error("Preset lacks $key.")
            return path(v.owner,v.text)
        }
        fun source(file: String, parents: Set<String>, optional: Boolean = false): String {
            require(file !in parents && parents.size < 16) { "Cyclic shader include." }
            val contents = try { text(file) } catch (e: java.io.FileNotFoundException) {
                if (optional) return "" else throw e
            }
            return contents.lineSequence().joinToString("\n") { line ->
                val match = include.matchEntire(line)
                if (match == null) line else {
                    val child = path(file,match.groupValues[2])
                    source(child,parents+file,optional=match.groupValues[1]!="include")
                }
            }
        }
        fun wrap(key:String)=get(key,if(slang)"clamp_to_border" else "clamp_to_edge").also {require(it in wraps) {"Unsupported texture wrap $it."}}
        val count=get("shaders").toInt()
        require(count in 1..12) { "Choose a preset with 1–12 passes." }
        val feedback=get("feedback_pass","-1").toInt()
        require(feedback in -1 until count) { "Feedback refers to a missing pass." }
        require(get("imports").isEmpty()) { "Game-memory shader inputs are unsupported." }
        val parameters=linkedMapOf<String,ShaderParameter>()
        val aliases=mutableSetOf<String>()
        val passes=List(count){ i ->
            val file=resource("shader$i")
            require(file.endsWith(if(slang)".slang" else ".glsl",true)) { "Shader source must match the preset format." }
            val glsl=source(file,emptySet())
            val stages=if(slang)SlangSource.read(glsl) else null
            for(line in glsl.lineSequence()){
                val match=pragma.matchEntire(line) ?: continue
                val (key,label,initial,low,high,increment)=match.destructured
                val lo=low.toFloat(); val hi=high.toFloat()
                val step=increment.toFloatOrNull() ?: (hi-lo)/10f
                val value=get(key,initial).toFloat()
                require(identifier.matches(key) && listOf(lo,hi,step,value).all(Float::isFinite) && lo<hi && step>0f) { "Invalid parameter $key." }
                val parameter=ShaderParameter(key,label.take(120),value.coerceIn(lo,hi),lo,hi,step)
                val old=parameters.put(key,parameter)
                require(old==null || old==parameter) { "Conflicting definitions for $key." }
            }
            fun scale(axis:String):PassScale {
                val type=get("scale_type_$axis$i",get("scale_type$i",if(i==count-1)"viewport" else "source"))
                val base=ScaleBase.entries.find { it.name.equals(type,true) } ?: error("Unsupported pass scale $type.")
                val number=get("scale_$axis$i",get("scale$i","1")).toFloat()
                require(number.isFinite() && number>0 && number<=if(base==ScaleBase.ABSOLUTE)8192f else 32f) { "Invalid pass size." }
                return PassScale(base,number)
            }
            val alias=get("alias$i")
            for(name in listOfNotNull(alias.takeIf(String::isNotEmpty),stages?.name).distinct())
                require(identifier.matches(name) && aliases.add(name)) { "Invalid or duplicate pass alias." }
            val mod=get("frame_count_mod$i","0").toInt().also {require(it>=0)}
            ShaderPass(glsl,file,flag("filter_linear$i"),wrap("wrap_mode$i"),scale("x"),scale("y"),alias,mod,flag("mipmap_input$i"),flag("float_framebuffer$i"),flag("srgb_framebuffer$i"),stages)
        }
        val names=get("textures").split(';').filter(String::isNotBlank)
        require(names.size<=8 && names.distinct()==names && names.all(identifier::matches)) { "Invalid lookup texture list." }
        require(parameters.size<=40) { "Too many shader parameters." }
        val luts=names.map { name -> ShaderLut(name,bytes(resource(name)),flag("${name}_linear",true),wrap("${name}_wrap_mode"),flag("${name}_mipmap")) }
        return ShaderPreset(passes,parameters.values.toList(),luts,feedback)
    }
}
