package org.retros.console.emulation.runtime

import android.view.Surface
import java.util.concurrent.atomic.AtomicInteger

/** Session boundary permits deterministic lifecycle/failure tests without substituting demo gameplay. */
internal interface NativeBackend {
    val asynchronous: Boolean get()=false
    val needsInitialSurface: Boolean get()=false
    val fileMemory: Boolean get()=false
    fun flushFiles(handle: Long){}
    fun running(handle: Long,value: Boolean){}
    fun volume(handle: Long,value: Float){}
    fun create(library: String,system: String,saves: String): Long
    fun option(handle: Long,key: String,value: String)
    fun inheritOption(handle: Long,key: String,fallback: String)=option(handle,key,fallback)
    fun load(handle: Long,path: String,data: ByteArray)
    fun prepareRestore(handle: Long){}
    fun info(handle: Long): DoubleArray
    fun frame(handle: Long,audio: ShortArray): Int
    fun buttons(handle: Long,value: Int)
    fun analog(handle: Long,values: IntArray){}
    fun triggers(handle: Long,left: Float,right: Float){}
    fun pointer(handle: Long,x: Int,y: Int,pressed: Boolean){}
    fun surface(handle: Long,surface: Surface?)
    fun saveState(handle: Long): ByteArray
    fun preview(handle: Long): IntArray = intArrayOf()
    fun loadState(handle: Long,bytes: ByteArray)
    fun saveMemory(handle: Long,type: Int): ByteArray
    fun loadMemory(handle: Long,type: Int,bytes: ByteArray)
    fun reset(handle: Long)
    fun close(handle: Long)
}
internal object JniNativeBackend: NativeBackend {
    override fun create(library: String,system: String,saves: String): Long {
        // Play!'s Android worker needs its JVM before retro_init starts that thread.
        if(library=="libretros_ps2.so")System.loadLibrary("retros_ps2")
        return NativeCore.create(library,system,saves)
    }
    override fun option(handle: Long,key: String,value: String)=NativeCore.option(handle,key,value)
    override fun running(handle: Long,value: Boolean)=NativeCore.running(handle,value)
    override fun load(handle: Long,path: String,data: ByteArray)=NativeCore.load(handle,path,data)
    override fun prepareRestore(handle: Long){check(NativeCore.frame(handle,ShortArray(32768))>=0) {"The core stopped while preparing the saved state."}}
    override fun info(handle: Long)=NativeCore.info(handle)
    override fun frame(handle: Long,audio: ShortArray)=NativeCore.frame(handle,audio)
    override fun buttons(handle: Long,value: Int)=NativeCore.buttons(handle,value)
    override fun analog(handle: Long,values: IntArray)=NativeCore.analog(handle,values[0],values[1],values[2],values[3])
    override fun triggers(handle: Long,left: Float,right: Float)=NativeCore.triggers(handle,(left*32767).toInt(),(right*32767).toInt())
    override fun pointer(handle: Long,x: Int,y: Int,pressed: Boolean)=NativeCore.pointer(handle,x,y,pressed)
    override fun surface(handle: Long,surface: Surface?)=NativeCore.surface(handle,surface)
    override fun saveState(handle: Long)=NativeCore.saveState(handle)
    override fun preview(handle: Long)=NativeCore.preview(handle)
    override fun loadState(handle: Long,bytes: ByteArray)=NativeCore.loadState(handle,bytes)
    override fun saveMemory(handle: Long,type: Int)=NativeCore.saveMemory(handle,type)
    override fun loadMemory(handle: Long,type: Int,bytes: ByteArray)=NativeCore.loadMemory(handle,type,bytes)
    override fun reset(handle: Long)=NativeCore.reset(handle)
    override fun close(handle: Long)=NativeCore.close(handle)
}
internal interface NativeAudioSink {
    val failure: String?
    val underruns: AtomicInteger
    fun offer(samples: ShortArray,size: Int)
    fun play()
    fun pause()
    fun close()
    fun volume(value: Float){}
}
