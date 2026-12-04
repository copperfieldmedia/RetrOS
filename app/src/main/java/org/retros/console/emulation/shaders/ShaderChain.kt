package org.retros.console.emulation.shaders

import android.graphics.BitmapFactory
import android.opengl.GLES20 as GL
import android.opengl.GLES30 as GL3
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Runs on the presentation GL thread. The emulator never shares GL bindings with the filter chain. */
internal class ShaderChain(private val preset: ShaderPreset) {
    private open class Image(val texture: Int, var width: Int, var height: Int)
    private class Target : Image(texture(),0,0) {
        val fbo=framebuffer()
        var format: Format?=null
    }
    private enum class Format(val internal:Int,val channels:Int,val type:Int,val bytes:Int) {
        RGBA8(GL3.GL_RGBA8,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,4),
        SRGB(GL3.GL_SRGB8_ALPHA8,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,4),
        RGBA16F(GL3.GL_RGBA16F,GL.GL_RGBA,GL3.GL_HALF_FLOAT,8),
        RGBA32F(GL3.GL_RGBA32F,GL.GL_RGBA,GL.GL_FLOAT,16),
        R8(GL3.GL_R8,GL3.GL_RED,GL.GL_UNSIGNED_BYTE,1),
        RG8(GL3.GL_RG8,GL3.GL_RG,GL.GL_UNSIGNED_BYTE,2),
        R16F(GL3.GL_R16F,GL3.GL_RED,GL3.GL_HALF_FLOAT,2),
        RG16F(GL3.GL_RG16F,GL3.GL_RG,GL3.GL_HALF_FLOAT,4),
        R32F(GL3.GL_R32F,GL3.GL_RED,GL.GL_FLOAT,4),
        RG32F(GL3.GL_RG32F,GL3.GL_RG,GL.GL_FLOAT,8);
        companion object {
            fun forPass(pass:ShaderPass)=when(val format=pass.slang?.format) {
                null -> if(pass.srgb) SRGB else if(pass.floating) RGBA16F else RGBA8
                "R8G8B8A8_UNORM" -> RGBA8
                "R8G8B8A8_SRGB" -> SRGB
                "R16G16B16A16_SFLOAT" -> RGBA16F
                "R32G32B32A32_SFLOAT" -> RGBA32F
                "R8_UNORM" -> R8
                "R8G8_UNORM" -> RG8
                "R16_SFLOAT" -> R16F
                "R16G16_SFLOAT" -> RG16F
                "R32_SFLOAT" -> R32F
                "R32G32_SFLOAT" -> RG32F
                else -> error("Unsupported Slang framebuffer format $format.")
            }
        }
    }
    private data class Uniform(val name:String,val at:Int,val type:Int) {
        fun size(w:Int,h:Int) {
            if(type==GL.GL_FLOAT_VEC4) GL.glUniform4f(at,w.toFloat(),h.toFloat(),1f/w,1f/h)
            else GL.glUniform2f(at,w.toFloat(),h.toFloat())
        }
        fun integer(value:Int) {
            if(type==GL3.GL_UNSIGNED_INT) GL3.glUniform1ui(at,value) else GL.glUniform1i(at,value)
        }
    }
    private data class Binding(val uniform:Uniform,val image:ImageRef)
    private val identity=FloatArray(16).also { android.opengl.Matrix.setIdentityM(it,0) }
    private val quad=buffer(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f))
    private val uv=buffer(floatArrayOf(0f,0f,1f,0f,0f,1f,1f,1f))
    private val buffers=IntArray(2)
    private val programs=mutableListOf<Program>()
    private val outputs=mutableListOf<Target>()
    private lateinit var original:Target
    private val history=mutableListOf<Target>()
    private val feedback=sortedMapOf<Int,Target>()
    private val owned=mutableListOf<Target>()
    private val lookup=mutableListOf<Image>()
    private val passSamplers=IntArray(preset.passes.size)
    private val lutSamplers=IntArray(preset.luts.size)
    private val formats=preset.passes.map(Format::forPass)
    private var copy:Program?=null
    private var externalBlit:Program?=null
    private val maximum=integer(GL.GL_MAX_TEXTURE_SIZE)
    private val units=integer(GL.GL_MAX_TEXTURE_IMAGE_UNITS)
    private val esVersion=integer(GL3.GL_MAJOR_VERSION)*100+integer(GL3.GL_MINOR_VERSION)*10
    private val borderSupport=esVersion>=320 || GL.glGetString(GL.GL_EXTENSIONS).orEmpty().split(' ').any {
        it=="GL_EXT_texture_border_clamp" || it=="GL_OES_texture_border_clamp"
    }
    private val widths=IntArray(preset.passes.size)
    private val heights=IntArray(preset.passes.size)
    private var previousFrame:Int?=null
    private var previousTimeline=0
    private var viewWidth=0
    private var viewHeight=0
    private var firstDraw=true
    private val mipmapped=mutableSetOf<Int>()
    private val dynamicMips=preset.passes.any { it.mipmap }
    private var lookupBytes=0L

    init {
        try {
            GL.glGenBuffers(2,buffers,0)
            for ((index,data) in listOf(quad,uv).withIndex()) {
                GL.glBindBuffer(GL.GL_ARRAY_BUFFER,buffers[index])
                GL.glBufferData(GL.GL_ARRAY_BUFFER,data.remaining()*4,data,GL.GL_STATIC_DRAW)
            }
            val vertex="attribute vec4 VertexCoord; attribute vec2 TexCoord; uniform mat4 UvMatrix; uniform float FlipY; varying vec2 uv; void main(){ gl_Position=vec4(VertexCoord.x,VertexCoord.y*FlipY,0.,1.); uv=(UvMatrix*vec4(TexCoord,0.,1.)).xy; }"
            fun fragment(sampler:String)="precision highp float; uniform $sampler Texture; varying vec2 uv; void main(){gl_FragColor=vec4(texture2D(Texture,uv).rgb,1.);}"
            copy=Program(vertex,fragment("sampler2D"))
            externalBlit=Program(vertex,"#extension GL_OES_EGL_image_external : require\n"+fragment("samplerExternalOES"))
            original=newTarget()
            GL3.glGenSamplers(passSamplers.size,passSamplers,0)
            for ((i,pass) in preset.passes.withIndex()) {
                configureSampler(passSamplers[i],pass.linear,pass.wrap,pass.mipmap)
                outputs+=newTarget()
                try {
                    val stages=pass.slang
                    programs+=if(stages==null) Program(stage(pass.source,"VERTEX"),stage(pass.source,"FRAGMENT"),i)
                        else Program(SlangCompiler.compile(stages.vertex,true,esVersion),SlangCompiler.compile(stages.fragment,false,esVersion),i)
                } catch(e:RuntimeException) { throw IllegalStateException("${pass.file.substringAfterLast('/')}: ${e.message}",e) }
            }
            val refs=programs.flatMap { p -> (p.samples+p.sizes).map { it.image } }
            repeat((refs.filter {it.kind==ImageKind.HISTORY}.maxOfOrNull {it.index} ?: -1)+1) { history+=newTarget() }
            for (i in refs.filter {it.kind==ImageKind.FEEDBACK}.map {it.index}.distinct()) feedback[i]=newTarget()
            if(lutSamplers.isNotEmpty()) GL3.glGenSamplers(lutSamplers.size,lutSamplers,0)
            for ((i,lut) in preset.luts.withIndex()) {
                configureSampler(lutSamplers[i],lut.linear,lut.wrap,lut.mipmap)
                val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(lut.bytes,0,lut.bytes.size,bounds)
                require(bounds.outWidth in 1..minOf(maximum,4096) && bounds.outHeight in 1..minOf(maximum,4096) &&
                    bounds.outWidth.toLong()*bounds.outHeight<=4_194_304) { "Lookup texture ${lut.name} has unsupported dimensions." }
                lookupBytes+=bounds.outWidth.toLong()*bounds.outHeight*(if(lut.mipmap)6 else 4)
                require(lookupBytes<=MEMORY_BUDGET) { "Lookup textures exceed the GPU memory budget." }
                val bitmap=BitmapFactory.decodeByteArray(lut.bytes,0,lut.bytes.size,BitmapFactory.Options().apply {inScaled=false;inPremultiplied=false})
                    ?: error("Cannot decode lookup texture ${lut.name}.")
                try {
                    val image=Image(texture(),bitmap.width,bitmap.height)
                    lookup+=image
                    GL.glBindTexture(GL.GL_TEXTURE_2D,image.texture)
                    GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,bitmap,0)
                    if(lut.mipmap) GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
                    checkGl("Uploading ${lut.name}")
                } finally { bitmap.recycle() }
            }
        } catch(e:RuntimeException) { close();throw e }
    }

    private fun newTarget()=Target().also {owned+=it}
    private fun usesTarget(i:Int,ow:Int,oh:Int)=preset.isSlang || i!=outputs.lastIndex || i in feedback ||
        widths[i]!=ow || heights[i]!=oh || formats[i]!=Format.RGBA8

    fun draw(inputTexture:Int,matrix:FloatArray,iw:Int,ih:Int,ow:Int,oh:Int,frame:Int,parameters:Map<String,Float>,
        timeline:Int=0,aspect:Float=iw.toFloat()/ih,fps:Float=60f,deltaMicros:Int=16667) {
        if(minOf(iw,ih,ow,oh)<=0)return
        require(iw<=maximum && ih<=maximum) { "Game image exceeds the GPU texture limit." }
        var w=iw
        var h=ih
        var bytes=iw.toLong()*ih*4*(1+history.size)
        for ((i,pass) in preset.passes.withIndex()) {
            w=pass.x.pixels(w,ow); h=pass.y.pixels(h,oh)
            require(w in 1..maximum && h in 1..maximum) { "Pass ${i+1} exceeds the GPU texture limit." }
            widths[i]=w; heights[i]=h
            if(usesTarget(i,ow,oh)) bytes+=w.toLong()*h*formats[i].bytes*(if(i in feedback)2 else 1)
        }
        require(lookupBytes+bytes+(if(dynamicMips)bytes/2 else 0)<=MEMORY_BUDGET) {
            "Preset exceeds the 128 MiB texture budget at this resolution."
        }
        GL.glDisable(GL.GL_BLEND);GL.glDisable(GL.GL_DEPTH_TEST);GL.glDisable(GL.GL_SCISSOR_TEST)
        val reset=original.width!=iw || original.height!=ih || viewWidth!=ow || viewHeight!=oh || previousTimeline!=timeline
        if(!reset && previousFrame!=null && previousFrame!=frame) {
            // Rotate handles, not pixels. A parameter edit or a paused redraw uses the same past.
            if(history.isNotEmpty()) {
                val recycled=history.removeAt(history.lastIndex)
                history.add(0,original)
                original=recycled
            }
            for(entry in feedback.entries) {
                val lastOutput=outputs[entry.key]
                outputs[entry.key]=entry.value
                entry.setValue(lastOutput)
            }
        }
        if(reset || previousFrame==null) {
            for(t in history) target(t,iw,ih,Format.RGBA8,clear=true)
            for((i,t) in feedback) target(t,widths[i],heights[i],formats[i],clear=true)
        }
        viewWidth=ow; viewHeight=oh; previousTimeline=timeline
        mipmapped.clear()
        target(original,iw,ih,Format.RGBA8)
        blit(checkNotNull(externalBlit),0x8d65,inputTexture,matrix,preset.isSlang)
        var input:Image=original
        for((i,pass) in preset.passes.withIndex()) {
            w=widths[i];h=heights[i]
            val offscreen=usesTarget(i,ow,oh)
            if(offscreen) target(outputs[i],w,h,formats[i]) else screen(w,h)
            val p=programs[i]
            p.begin()
            fun image(ref:ImageRef):Image=when(ref.kind) {
                ImageKind.SOURCE -> input
                ImageKind.ORIGINAL -> original
                ImageKind.HISTORY -> history[ref.index]
                ImageKind.PASS -> outputs[ref.index]
                ImageKind.FEEDBACK -> feedback.getValue(ref.index)
                ImageKind.LUT -> lookup[ref.index]
            }
            for((unit,binding) in p.samples.withIndex()) {
                val ref=binding.image
                val img=image(ref)
                GL.glActiveTexture(GL.GL_TEXTURE0+unit)
                GL.glBindTexture(GL.GL_TEXTURE_2D,img.texture)
                val sampler=if(ref.kind==ImageKind.LUT) lutSamplers[ref.index] else {
                    val owner=when(ref.kind) {
                        ImageKind.ORIGINAL,ImageKind.HISTORY -> 0
                        ImageKind.PASS,ImageKind.FEEDBACK -> (ref.index+1).coerceAtMost(outputs.lastIndex)
                        else -> i
                    }
                    if(preset.passes[owner].mipmap && mipmapped.add(img.texture)) GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
                    passSamplers[owner]
                }
                GL3.glBindSampler(unit,sampler)
                GL.glUniform1i(binding.uniform.at,unit)
            }
            for((u,ref) in p.sizes) image(ref).let {u.size(it.width,it.height)}
            p.applyFrame(w,h,ow,oh,if(pass.frameMod==0)frame else frame%pass.frameMod,aspect,fps,deltaMicros)
            p.parameters(parameters)
            p.draw()
            if(offscreen) input=outputs[i]
            if(i==outputs.lastIndex && offscreen) {
                screen(ow,oh)
                GL.glActiveTexture(GL.GL_TEXTURE0);GL.glBindTexture(GL.GL_TEXTURE_2D,input.texture)
                sampling(pass.linear,"clamp_to_edge",false)
                blit(checkNotNull(copy),GL.GL_TEXTURE_2D,input.texture,identity,preset.isSlang)
            }
        }
        if(firstDraw || reset) {checkGl("Presenting shader preset");firstDraw=false}
        previousFrame=frame
    }

    private fun blit(p:Program,target:Int,id:Int,matrix:FloatArray,flip:Boolean) {
        p.begin()
        GL.glActiveTexture(GL.GL_TEXTURE0);GL3.glBindSampler(0,0);GL.glBindTexture(target,id)
        GL.glUniform1i(p.textureLocation,0);GL.glUniformMatrix4fv(p.matrixLocation,1,false,matrix,0)
        GL.glUniform1f(p.flipLocation,if(flip)-1f else 1f)
        p.draw()
    }
    private fun screen(w:Int,h:Int){GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,0);GL.glViewport(0,0,w,h)}
    private fun target(t:Target,w:Int,h:Int,format:Format,clear:Boolean=false) {
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,t.fbo)
        if(t.width!=w || t.height!=h || t.format!=format) {
            GL.glBindTexture(GL.GL_TEXTURE_2D,t.texture);sampling(false,"clamp_to_edge",false)
            GL.glTexImage2D(GL.GL_TEXTURE_2D,0,format.internal,w,h,0,format.channels,format.type,null)
            GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER,GL.GL_COLOR_ATTACHMENT0,GL.GL_TEXTURE_2D,t.texture,0)
            check(GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER)==GL.GL_FRAMEBUFFER_COMPLETE) { "The GPU cannot render the requested ${format.name} framebuffer." }
            checkGl("Allocating shader framebuffer")
            t.width=w;t.height=h;t.format=format
        }
        GL.glViewport(0,0,w,h)
        if(clear) { GL.glClearColor(0f,0f,0f,0f);GL.glClear(GL.GL_COLOR_BUFFER_BIT) }
    }
    private fun configureSampler(id:Int,linear:Boolean,wrap:String,mipmap:Boolean) {
        check(wrap!="clamp_to_border" || borderSupport) { "This shader requires GPU border clamping." }
        val mag=if(linear)GL.GL_LINEAR else GL.GL_NEAREST
        val min=if(!mipmap)mag else if(linear) GL.GL_LINEAR_MIPMAP_LINEAR else GL.GL_NEAREST_MIPMAP_NEAREST
        val edge=when(wrap) {"repeat"->GL.GL_REPEAT;"mirrored_repeat"->GL.GL_MIRRORED_REPEAT;"clamp_to_border"->0x812d;else->GL.GL_CLAMP_TO_EDGE}
        GL3.glSamplerParameteri(id,GL.GL_TEXTURE_MIN_FILTER,min);GL3.glSamplerParameteri(id,GL.GL_TEXTURE_MAG_FILTER,mag)
        GL3.glSamplerParameteri(id,GL.GL_TEXTURE_WRAP_S,edge);GL3.glSamplerParameteri(id,GL.GL_TEXTURE_WRAP_T,edge)
    }

    private inner class Program(vertex:String,fragment:String,index:Int=-1) {
        val id=link(vertex,fragment)
        val textureLocation=GL.glGetUniformLocation(id,"Texture")
        val matrixLocation=GL.glGetUniformLocation(id,"UvMatrix")
        val flipLocation=GL.glGetUniformLocation(id,"FlipY")
        val samples=mutableListOf<Binding>()
        val sizes=mutableListOf<Binding>()
        private val builtins=mutableListOf<Uniform>()
        private val controls=mutableListOf<Pair<Uniform,ShaderParameter>>()
        private var lastParameters:Map<String,Float>?=null
        private val attributes=buildList {
            val n=IntArray(1);val type=IntArray(1);val size=IntArray(1)
            GL.glGetProgramiv(id,GL.GL_ACTIVE_ATTRIBUTES,n,0)
            for(i in 0 until n[0]) {val name=GL.glGetActiveAttrib(id,i,size,0,type,0);add(name to GL.glGetAttribLocation(id,name))}
        }
        init {
            try {
                if(index>=0) {
                    val bindings=ShaderBindings(preset,index)
                    val n=IntArray(1);val type=IntArray(1);val size=IntArray(1)
                    GL.glGetProgramiv(id,GL.GL_ACTIVE_UNIFORMS,n,0)
                    for(i in 0 until n[0]) {
                        val raw=GL.glGetActiveUniform(id,i,size,0,type,0)
                        val name=if(preset.isSlang)raw.substringAfterLast('.').removePrefix("RetrosTex") else raw
                        val u=Uniform(name,GL.glGetUniformLocation(id,raw),type[0])
                        if(u.at<0)continue
                        val param=preset.parameters.find {it.key==name}
                        when {
                            u.type==GL.GL_SAMPLER_2D -> samples+=Binding(u,bindings.texture(name))
                            param!=null -> {require(u.type==GL.GL_FLOAT) {"Expected a float for $name."};controls+=u to param}
                            name in FRAME_UNIFORMS -> builtins+=u
                            u.type==GL.GL_FLOAT_VEC2 || u.type==GL.GL_FLOAT_VEC4 -> {
                                val ref=bindings.size(name)
                                if(ref!=null) sizes+=Binding(u,ref) else require(!preset.isSlang) {"Unknown Slang uniform $name."}
                            }
                            preset.isSlang -> error("Unsupported Slang uniform $name.")
                        }
                    }
                    require(samples.size<=units) {"Shader pass exceeds the GPU texture unit limit."}
                }
            } catch(e:RuntimeException) { GL.glDeleteProgram(id);throw e }
        }
        fun applyFrame(w:Int,h:Int,ow:Int,oh:Int,frame:Int,aspect:Float,fps:Float,delta:Int) {
            for(u in builtins) when(u.name) {
                "MVPMatrix","MVP" -> GL.glUniformMatrix4fv(u.at,1,false,identity,0)
                "OutputSize" -> u.size(w,h)
                "FinalViewportSize" -> u.size(ow,oh)
                "FrameCount" -> u.integer(frame)
                "FrameDirection","CurrentSubFrame","TotalSubFrames" -> u.integer(1)
                "Rotation" -> u.integer(0)
                "OriginalAspect","OriginalAspectRotated" -> GL.glUniform1f(u.at,aspect)
                "OriginalFPS" -> GL.glUniform1f(u.at,fps)
                "FrameTimeDelta" -> u.integer(delta)
            }
        }
        fun parameters(values:Map<String,Float>) {
            if(lastParameters==values)return
            for((u,p) in controls)GL.glUniform1f(u.at,(values[p.key] ?: p.initial).coerceIn(p.min,p.max))
            lastParameters=values
        }
        fun begin() {
            GL.glUseProgram(id)
            for((name,at) in attributes) {
                if(name.equals("color",true)) {GL.glDisableVertexAttribArray(at);GL.glVertexAttrib4f(at,1f,1f,1f,1f)}
                else {
                    GL.glBindBuffer(GL.GL_ARRAY_BUFFER,buffers[if(name=="VertexCoord")0 else 1])
                    GL.glEnableVertexAttribArray(at);GL.glVertexAttribPointer(at,2,GL.GL_FLOAT,false,0,0)
                }
            }
        }
        fun draw(){GL.glDrawArrays(GL.GL_TRIANGLE_STRIP,0,4);for((_,at) in attributes)GL.glDisableVertexAttribArray(at)}
    }
    fun close(){
        GL.glDeleteBuffers(buffers.size,buffers,0)
        for(p in programs)GL.glDeleteProgram(p.id)
        copy?.let{GL.glDeleteProgram(it.id)};externalBlit?.let{GL.glDeleteProgram(it.id)}
        val textures=(owned.map {it.texture}+lookup.map {it.texture}).toIntArray()
        GL.glDeleteTextures(textures.size,textures,0)
        val fb=owned.map {it.fbo}.toIntArray();GL.glDeleteFramebuffers(fb.size,fb,0)
        val samplers=passSamplers+lutSamplers
        GL3.glDeleteSamplers(samplers.size,samplers,0)
        programs.clear();owned.clear();lookup.clear()
    }
    companion object {
        private const val MEMORY_BUDGET=128L*1024*1024
        private val FRAME_UNIFORMS=setOf("MVP","MVPMatrix","OutputSize","FinalViewportSize","FrameCount","FrameDirection","CurrentSubFrame","TotalSubFrames","Rotation","OriginalAspect","OriginalAspectRotated","OriginalFPS","FrameTimeDelta")
        private fun integer(key:Int)=IntArray(1).also {GL.glGetIntegerv(key,it,0)}[0]
        private fun texture()=IntArray(1).also {GL.glGenTextures(1,it,0)}[0]
        private fun framebuffer()=IntArray(1).also {GL.glGenFramebuffers(1,it,0)}[0]
        private fun buffer(values:FloatArray):FloatBuffer=ByteBuffer.allocateDirect(values.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {put(values);position(0)}
        private fun checkGl(label:String){val code=GL.glGetError();check(code==GL.GL_NO_ERROR){"$label failed (GL ${code.toString(16)})."}}
        private fun sampling(linear:Boolean,wrap:String,mipmap:Boolean){
            val mag=if(linear)GL.GL_LINEAR else GL.GL_NEAREST
            val min=if(!mipmap)mag else if(linear)GL.GL_LINEAR_MIPMAP_LINEAR else GL.GL_NEAREST_MIPMAP_NEAREST
            val edge=when(wrap){"repeat"->GL.GL_REPEAT;"mirrored_repeat"->GL.GL_MIRRORED_REPEAT;"clamp_to_border"->0x812d;else->GL.GL_CLAMP_TO_EDGE}
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,mag);GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,min)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,edge);GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,edge)
        }
        private val parameterPragma = Regex("""(?m)^[ \t]*#[ \t]*pragma[ \t]+parameter\b[^\r\n]*""")
        internal fun stage(source:String,stage:String):String {
            val version=Regex("""(?m)^\s*#version[ \t]+([^\r\n]+)""").find(source)
            val line=version?.groupValues?.get(1)?.trim()
            require(line==null || line in setOf("100","300 es","310 es","320 es")) {"This shader targets desktop GLSL rather than OpenGL ES."}
            // The preset reader already consumed parameter metadata. Several GLES drivers
            // reject the quoted display name even when they otherwise ignore unknown pragmas.
            val body=parameterPragma.replace(if(version!=null)source.removeRange(version.range) else source,"")
            return (line?.let {"#version $it\n"} ?: "")+"#define $stage 1\n#define PARAMETER_UNIFORM 1\n"+body
        }
        private fun compile(type:Int,source:String):Int {
            val id=GL.glCreateShader(type);GL.glShaderSource(id,source);GL.glCompileShader(id)
            val ok=IntArray(1);GL.glGetShaderiv(id,GL.GL_COMPILE_STATUS,ok,0)
            if(ok[0]==0){val reason=GL.glGetShaderInfoLog(id).take(240);GL.glDeleteShader(id);error(reason.ifBlank {"Shader compile failed."})}
            return id
        }
        private fun link(vertex:String,fragment:String):Int {
            val vs=compile(GL.GL_VERTEX_SHADER,vertex)
            try {
                val fs=compile(GL.GL_FRAGMENT_SHADER,fragment)
                try {
                    val id=GL.glCreateProgram();GL.glAttachShader(id,vs);GL.glAttachShader(id,fs);GL.glLinkProgram(id)
                    val ok=IntArray(1);GL.glGetProgramiv(id,GL.GL_LINK_STATUS,ok,0)
                    if(ok[0]==0){val reason=GL.glGetProgramInfoLog(id).take(240);GL.glDeleteProgram(id);error(reason.ifBlank {"Shader link failed."})}
                    return id
                }finally {GL.glDeleteShader(fs)}
            }finally {GL.glDeleteShader(vs)}
        }
    }
}
