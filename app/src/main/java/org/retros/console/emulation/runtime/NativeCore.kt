package org.retros.console.emulation.runtime

/** JNI handles stay inside the session controller; Compose sees immutable status only. */
internal object NativeCore {
    init { System.loadLibrary("retros_jni") }
    external fun create(library: String, system: String, saves: String): Long
    external fun arcadeChecksums(library: String,path: String): LongArray
    external fun option(handle: Long, key: String, value: String)
    external fun running(handle: Long,value: Boolean)
    external fun load(handle: Long, path: String, data: ByteArray)
    external fun achievementHash(console:Int,names:Array<String>,fds:IntArray):String?
    external fun achievementStart(handle:Long,console:Int,hash:String,user:String,secret:String,token:Boolean):Boolean
    external fun achievementStartDolphin(console:Int,banks:LongArray,hash:String,user:String,secret:String,token:Boolean):Boolean
    external fun achievementDolphinFrame()
    external fun achievementDolphinReset()
    external fun achievementDolphinClose()
    external fun achievementPoll(handle:Long):Array<String>?
    external fun achievementAnswer(handle:Long,request:Int,status:Int,body:ByteArray)
    external fun info(handle: Long): DoubleArray
    external fun titleId(handle: Long,path: String): Long
    external fun frame(handle: Long, audio: ShortArray): Int
    external fun buttons(handle: Long, value: Int)
    external fun triggers(handle: Long,left: Int,right: Int)
    external fun pointer(handle: Long,x: Int,y: Int,pressed: Boolean)
    external fun mouse(handle: Long,pressed: Boolean)
    external fun analog(handle: Long,lx: Int,ly: Int,rx: Int,ry: Int)
    external fun surface(handle: Long, surface: android.view.Surface?)
    external fun saveState(handle: Long): ByteArray
    external fun preview(handle: Long): IntArray
    external fun loadState(handle: Long, bytes: ByteArray)
    external fun saveMemory(handle: Long, type: Int): ByteArray
    external fun loadMemory(handle: Long, type: Int, bytes: ByteArray)
    external fun reset(handle: Long)
    external fun close(handle: Long)
}
