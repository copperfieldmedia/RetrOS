package org.retros.console.emulation.shaders

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20 as GL
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** The emulator owns the producer end of this queue. Only this thread touches its external texture. */
internal class ShaderSurface(context: Context, initial: VideoFilter,
    private val attach: (ShaderSurface, Surface) -> Unit,
    private val detach: (ShaderSurface) -> Unit,
    private val failed: (String, String) -> Unit
) : GLSurfaceView(context), GLSurfaceView.Renderer {
    @Volatile private var wanted = initial
    private val pending = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())
    private var callbacks: HandlerThread? = null
    private val transform = FloatArray(16)
    @Volatile private var producer: Surface? = null
    @Volatile private var stream: SurfaceTexture? = null
    private var texture = 0
    private var outWidth = 0
    private var outHeight = 0
    private var inputWidth = 0
    private var inputHeight = 0
    private var renderedPreset: ShaderPreset? = null
    private var graph: ShaderChain? = null
    private var frame = 0
    private var timestamp = 0L
    private var deltaMicros = 0
    private var drawnTimeline = initial.timeline
    private var hasFrame = false
    private var errorId: String? = null
    private var firstDraw = true

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8,8,8,8,0,0)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun configure(value: VideoFilter) {
        if (wanted == value) return
        wanted = value
        requestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A replacement EGL context has its own names and owns no resources from the old one.
        disposeStream()
        graph = null
        renderedPreset = null
        errorId = null
        inputWidth = 0
        inputHeight = 0
        hasFrame = false
        frame = 0
        timestamp = 0L
        deltaMicros = 0
        try {
            texture = IntArray(1).also { GL.glGenTextures(1,it,0) }[0]
            GL.glBindTexture(GL_TEXTURE_EXTERNAL_OES,texture)
            for (key in listOf(GL.GL_TEXTURE_MIN_FILTER,GL.GL_TEXTURE_MAG_FILTER))
                GL.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,key,GL.GL_NEAREST)
            for (key in listOf(GL.GL_TEXTURE_WRAP_S,GL.GL_TEXTURE_WRAP_T))
                GL.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,key,GL.GL_CLAMP_TO_EDGE)
            val receiver = SurfaceTexture(texture)
            stream = receiver
            resizeProducer(wanted)
            producer = Surface(receiver)
            val listenerThread = callbacks ?: HandlerThread("RetrOS shader frames").also { it.start(); callbacks=it }
            receiver.setOnFrameAvailableListener({
                if (stream === receiver && pending.compareAndSet(false,true)) requestRender()
            },Handler(listenerThread.looper))
        } catch (e: RuntimeException) { fail(wanted,e) }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        outWidth = w
        outHeight = h
        val input = producer ?: return
        resizeProducer(wanted)
        main.post { if (producer === input && isAttachedToWindow && holder.surface.isValid) attach(this,input) }
    }

    override fun onDrawFrame(gl: GL10?) {
        val spec = wanted
        if (errorId == spec.selection.id) return
        try {
            if (renderedPreset !== spec.preset) {
                val next = ShaderChain(spec.preset)
                graph?.close()
                graph = next
                renderedPreset = spec.preset
                errorId = null
                firstDraw = true
                android.util.Log.i("RetrOSShaders","Loaded ${spec.selection.id} (${spec.preset.passes.size} passes)")
            }
            resizeProducer(spec)
            if (pending.getAndSet(false)) {
                val input = stream ?: return
                input.updateTexImage()
                input.getTransformMatrix(transform)
                val time=input.timestamp
                deltaMicros=if(timestamp>0 && time>timestamp)((time-timestamp)/1000).coerceIn(1,Int.MAX_VALUE.toLong()).toInt()
                    else (1_000_000f/spec.fps.coerceAtLeast(1f)).toInt()
                timestamp=time
                drawnTimeline=spec.timeline
                hasFrame = true
                frame = (frame + 1) and Int.MAX_VALUE
            }
            if (hasFrame && drawnTimeline==spec.timeline && outWidth>0 && outHeight>0) {
                graph?.draw(texture,transform,inputWidth,inputHeight,outWidth,outHeight,frame,spec.selection.parameters,
                    spec.timeline,spec.aspect,spec.fps,deltaMicros)
                if (firstDraw) {
                    android.util.Log.i("RetrOSShaders","Presented ${spec.selection.id} ${inputWidth}x${inputHeight} → ${outWidth}x${outHeight}")
                    firstDraw=false
                }
            }
        } catch (e: RuntimeException) { fail(spec,e) }
    }

    private fun resizeProducer(spec: VideoFilter) {
        val w = spec.width.coerceAtLeast(1)
        val h = spec.height.coerceAtLeast(1)
        if (inputWidth == w && inputHeight == h) return
        stream?.setDefaultBufferSize(w,h)
        inputWidth = w
        inputHeight = h
    }
    private fun fail(spec: VideoFilter, e: RuntimeException) {
        errorId = spec.selection.id
        android.util.Log.w("RetrOSShaders","Could not present $errorId",e)
        main.post { if (isAttachedToWindow && wanted.selection.id == spec.selection.id)
            failed(spec.selection.id,e.message ?: "The graphics driver rejected this preset.") }
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        detach(this)
        super.surfaceDestroyed(holder)
    }
    private fun disposeStream() {
        producer?.release()
        producer = null
        stream?.setOnFrameAvailableListener(null)
        stream?.release()
        stream = null
        pending.set(false)
    }
    override fun onDetachedFromWindow() {
        detach(this)
        super.onDetachedFromWindow() // joins the GL thread and destroys its context and GL objects
        disposeStream()
        callbacks?.quitSafely()
        callbacks=null
        graph = null
        renderedPreset = null
    }
}

internal data class VideoFilter(val preset: ShaderPreset,val selection: ShaderSelection,val width:Int,val height:Int,
    val aspect:Float,val fps:Float,val timeline:Int)
