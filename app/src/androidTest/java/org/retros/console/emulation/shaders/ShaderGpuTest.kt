package org.retros.console.emulation.shaders

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.net.Uri
import android.opengl.EGL14 as EGL
import android.opengl.EGLConfig
import android.opengl.GLES20 as GL
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Real BufferQueue producer, device GPU, pass framebuffers and pixel readback. No game files or profiles are changed. */
@RunWith(AndroidJUnit4::class)
class ShaderGpuTest {
    private val target get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun gpu(checks:(Int,FloatArray)->Unit) {
        val display=EGL.eglGetDisplay(EGL.EGL_DEFAULT_DISPLAY)
        check(EGL.eglInitialize(display,IntArray(1),0,IntArray(1),0))
        val configs=arrayOfNulls<EGLConfig>(1)
        val attrs=intArrayOf(EGL.EGL_SURFACE_TYPE,EGL.EGL_PBUFFER_BIT,EGL.EGL_RENDERABLE_TYPE,0x40,
            EGL.EGL_RED_SIZE,8,EGL.EGL_GREEN_SIZE,8,EGL.EGL_BLUE_SIZE,8,EGL.EGL_ALPHA_SIZE,8,EGL.EGL_NONE)
        check(EGL.eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val ctx=EGL.eglCreateContext(display,configs[0],EGL.EGL_NO_CONTEXT,intArrayOf(EGL.EGL_CONTEXT_CLIENT_VERSION,3,EGL.EGL_NONE),0)
        val out=EGL.eglCreatePbufferSurface(display,configs[0],intArrayOf(EGL.EGL_WIDTH,64,EGL.EGL_HEIGHT,64,EGL.EGL_NONE),0)
        check(EGL.eglMakeCurrent(display,out,out,ctx))
        try {
            val ids=IntArray(1)
            GL.glGenTextures(1,ids,0);GL.glBindTexture(GL_TEXTURE_EXTERNAL_OES,ids[0])
            GL.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL.GL_TEXTURE_MIN_FILTER,GL.GL_NEAREST)
            GL.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL.GL_TEXTURE_MAG_FILTER,GL.GL_NEAREST)
            val st=SurfaceTexture(ids[0])
            val input=Surface(st)
            try {
                st.setDefaultBufferSize(16,16)
                val ready=CountDownLatch(1)
                st.setOnFrameAvailableListener({ready.countDown()},Handler(Looper.getMainLooper()))
                val canvas=input.lockCanvas(null)
                canvas.drawColor(Color.BLUE)
                val paint=Paint().apply {color=Color.RED;isAntiAlias=false}
                canvas.drawRect(0f,0f,16f,8f,paint)
                paint.color=Color.WHITE
                canvas.drawLine(0f,0f,15f,15f,paint)
                input.unlockCanvasAndPost(canvas)
                assertTrue("producer submitted a frame",ready.await(5,TimeUnit.SECONDS))
                st.updateTexImage()
                val uv=FloatArray(16);st.getTransformMatrix(uv)
                checks(ids[0],uv)
            }finally{input.release();st.release();GL.glDeleteTextures(1,ids,0)}
        } finally {
            EGL.eglMakeCurrent(display,EGL.EGL_NO_SURFACE,EGL.EGL_NO_SURFACE,EGL.EGL_NO_CONTEXT)
            EGL.eglDestroySurface(display,out);EGL.eglDestroyContext(display,ctx);EGL.eglReleaseThread();EGL.eglTerminate(display)
        }
    }
    private fun draw(chain:ShaderChain,texture:Int,uv:FloatArray,parameters:Map<String,Float> = emptyMap(),inputSize:Int=16,
        frame:Int=12,timeline:Int=0):ByteArray {
        chain.draw(texture,uv,inputSize,inputSize,64,64,frame,parameters,timeline)
        val pixels=ByteBuffer.allocateDirect(64*64*4)
        GL.glReadPixels(0,0,64,64,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,pixels)
        assertEquals("GPU draw",GL.GL_NO_ERROR,GL.glGetError())
        return ByteArray(pixels.capacity()).also {pixels.get(it)}
    }
    @Test fun slangReadsRealInputHistoryAndRecursiveFeedbackWithoutAdvancingOnRedraw() = gpu {texture,uv->
        val source="""
            #version 450
            #pragma name Echo
            #pragma parameter MODE "Input to display" 0.0 0.0 4.0 1.0
            layout(std140,set=0,binding=0) uniform U { mat4 MVP; vec4 OriginalHistorySize1; } data;
            layout(push_constant) uniform P { float MODE; } controls;
            #pragma stage vertex
            layout(location=0) in vec4 p;
            layout(location=1) in vec2 tc;
            layout(location=0) out vec2 fromVertex;
            void main(){ gl_Position=data.MVP*p; fromVertex=tc; }
            #pragma stage fragment
            layout(location=0) in vec2 coords;
            layout(location=0) out vec4 color;
            layout(set=0,binding=1) uniform sampler2D Source;
            layout(set=0,binding=2) uniform sampler2D OriginalHistory1;
            layout(set=0,binding=3) uniform sampler2D EchoFeedback;
            void main(){
                if(controls.MODE<0.5) color=texture(Source,coords);
                else if(controls.MODE<1.5) color=texture(OriginalHistory1,coords);
                else if(controls.MODE<2.5) color=mix(texture(Source,coords),texture(EchoFeedback,coords),0.5);
                else if(controls.MODE<3.5) color=vec4(coords.y,data.OriginalHistorySize1.z*16.,0.,1.);
                else color=texture(EchoFeedback,coords);
            }
        """.trimIndent()
        val pack=mapOf("test.slangp" to "shaders=1\nshader0=echo.slang\nwrap_mode0=clamp_to_edge","echo.slang" to source)
        val chain=ShaderChain(ShaderPresetReader.read("test.slangp"){pack.getValue(it).toByteArray()})
        val flip=FloatArray(16).also {android.opengl.Matrix.setIdentityM(it,0);it[5]=-1f;it[13]=1f}
        val changed=FloatArray(16).also {android.opengl.Matrix.multiplyMM(it,0,uv,0,flip,0)}
        fun rgb(mode:Int,frame:Int,matrix:FloatArray=uv,timeline:Int=0,size:Int=16):List<Int> {
            val pixels=draw(chain,texture,matrix,mapOf("MODE" to mode.toFloat()),size,frame,timeline)
            return (0..2).map {pixels[(50*64+52)*4+it].toInt() and 255}
        }
        try {
            assertEquals(listOf(0,0,0),rgb(1,1))
            assertEquals(listOf(255,0,0),rgb(0,1))
            assertEquals(listOf(255,0,0),rgb(1,2,changed))
            assertEquals(listOf(0,0,255),rgb(0,2,changed))
            assertEquals(listOf(255,0,0),rgb(1,2,changed))
            val mix=rgb(2,3,changed)
            assertTrue("red feedback and current blue: $mix",mix[0] in 126..129 && mix[2] in 126..129)
            assertEquals(mix,rgb(2,3,changed))
            assertEquals(mix,rgb(4,4))
            val coordinates=rgb(3,4)
            assertTrue("top-left UV and reciprocal texture size: $coordinates",coordinates[0] in 40..65 && coordinates[1]==255)
            assertEquals(listOf(0,0,0),rgb(4,5,timeline=1))
            assertEquals(listOf(0,0,0),rgb(1,5,timeline=1))
            assertEquals(listOf(0,0,0),rgb(1,6,timeline=1,size=32))
        } finally { chain.close() }
    }
    @Test fun legacyGlslCanReadPreviousInputAndTheFinalFeedbackPass()=gpu {texture,uv->
        val glsl="""
            #pragma parameter TEST "Input" 0.0 0.0 2.0 1.0
            #ifdef VERTEX
            attribute vec4 VertexCoord; attribute vec2 TexCoord; varying vec2 v;
            void main(){gl_Position=VertexCoord;v=TexCoord;}
            #else
            precision highp float; varying vec2 v; uniform float TEST;
            uniform sampler2D Texture,PrevTexture,FeedbackTexture;
            void main(){gl_FragColor=TEST<0.5?texture2D(Texture,v):TEST<1.5?texture2D(PrevTexture,v):texture2D(FeedbackTexture,v);}
            #endif
        """.trimIndent()
        val chain=ShaderChain(ShaderPresetReader.read("demo.glslp"){if(it=="demo.glsl")glsl.toByteArray() else "shaders=1\nshader0=demo.glsl\nfeedback_pass=0".toByteArray()})
        fun red(mode:Float,frame:Int)=draw(chain,texture,uv,mapOf("TEST" to mode),frame=frame)[(50*64+52)*4].toInt() and 255
        try {
            assertEquals(0,red(1f,1));assertEquals(255,red(0f,1));assertEquals(255,red(2f,2));assertEquals(255,red(1f,2))
        } finally {chain.close()}
    }
    @Test fun twoPassSourceOrientationAndLiveShaderParameters() = gpu {id,uv->
        val chain=ShaderChain(ShaderLibrary.load(target,"crt-soft"))
        try {
            val flat=draw(chain,id,uv,mapOf("SATURATION" to 1f,"STRENGTH" to 0f))
            fun component(x:Int,y:Int,c:Int)=flat[(y*64+x)*4+c].toInt() and 255
            fun sample(x:Int,y:Int)=(0..2).map {component(x,y,it)}
            // Android Canvas draws a white diagonal through the top-left and bottom-right.
            // Sample inside the two solid-colour regions away from that interpolated edge.
            val bottom=sample(12,9)
            val top=sample(52,50)
            assertTrue("bottom stays blue, RGB $bottom",bottom[2]>230 && bottom[0]<20)
            assertTrue("top stays red, RGB $top",top[0]>230 && top[2]<20)
            val adjusted=draw(chain,id,uv,mapOf("SATURATION" to 0f,"STRENGTH" to .75f))
            assertTrue("two-pass adjustment changes actual game pixels",flat.indices.count {flat[it]!=adjusted[it]}>4096)
            val oneToOne=draw(chain,id,uv,mapOf("SATURATION" to 1f,"STRENGTH" to .75f),64)
            assertTrue("native-resolution output retains alternating CRT lines",(40..51).map {oneToOne[(it*64+52)*4]}.distinct().size>1)
        }finally{chain.close()}
        val lcd=ShaderChain(ShaderLibrary.load(target,"lcd-grid"))
        try {
            val plain=draw(lcd,id,uv,mapOf("GRID" to 0f))
            val grid=draw(lcd,id,uv,mapOf("GRID" to .8f))
            assertTrue(plain.indices.count {plain[it]!=grid[it]}>1000)
            val oneToOne=draw(lcd,id,uv,mapOf("GRID" to .8f),64)
            assertTrue("native-resolution output retains LCD cells",(36..48).map {oneToOne[(47*64+it)*4]}.distinct().size>1)
        }finally{lcd.close()}
    }
    private fun isolated(action:(Context)->Unit) {
        val dir=File(target.cacheDir,"shader-test-"+java.util.UUID.randomUUID()).apply {mkdirs()}
        try {action(object:ContextWrapper(target){override fun getFilesDir()=dir})}finally{dir.deleteRecursively()}
    }
    @Test fun zipImportPublishesAnEntireReferencedPresetAndIsIdempotent() = isolated {context->
        val archive=File(context.filesDir,"example.zip")
        ZipOutputStream(archive.outputStream()).use {zip->
            for((name,text) in mapOf("mypreset.glslp" to "#reference \"base/base.glslp\"\nGRID=0.6",
                    "base/base.glslp" to "shaders=1\nshader0=pixel.glsl",
                    "slang/tv.slangp" to "#reference \"base.slangp\"\nGLOW=0.7",
                    "slang/base.slangp" to "shaders=1\nshader0=glow.slang",
                    "slang/glow.slang" to "#version 450\n#include \"params.inc\"\n#pragma stage vertex\nvoid main(){}\n#pragma stage fragment\nvoid main(){}",
                    "slang/params.inc" to "#pragma parameter GLOW \"Glow\" 0.5 0 1 0.1",
                    "base/pixel.glsl" to context.assets.open("video-shaders/lcd.glsl").bufferedReader().use {it.readText()})){
                zip.putNextEntry(ZipEntry(name));zip.write(text.toByteArray());zip.closeEntry()
            }
        }
        val first=ShaderLibrary.importZip(context,Uri.fromFile(archive))
        val second=ShaderLibrary.importZip(context,Uri.fromFile(archive))
        assertEquals(first,second)
        val custom=first.single {it.file=="mypreset.glslp"}
        assertEquals(.6f,ShaderLibrary.load(context,custom).parameters.single().initial)
        val slang=ShaderLibrary.load(context,first.single {it.file=="slang/tv.slangp"})
        assertTrue(slang.isSlang)
        assertEquals(.7f,slang.parameters.single().initial)
        assertTrue(ShaderLibrary.inventory(context).installed.any {it.id==custom.id})
    }
    @Test fun optionalCatalogueDownloadsVerifyAndRenderOnThisGpu() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.shaderCatalogue")=="true")
        isolated {context->
            val items=ShaderLibrary.inventory(context).available
            assertEquals(13,items.size)
            val presets=items.map {item->item.id to ShaderLibrary.load(context,ShaderLibrary.download(context,item))}
            assertTrue(ShaderLibrary.inventory(context).available.isEmpty())
            gpu {texture,uv->for((name,preset) in presets) {
                val chain=ShaderChain(preset)
                try {
                    for(frame in 1..7)chain.draw(texture,uv,16,16,64,64,frame,emptyMap())
                    val image=draw(chain,texture,uv,frame=8)
                    assertTrue(name,image.indices.any {it%4!=3 && (image[it].toInt() and 255)>50})
                }
                finally {chain.close()}
            }}
        }
    }
}
