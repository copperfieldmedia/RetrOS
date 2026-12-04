package org.retros.console.emulation.runtime

import android.content.Context
import android.view.Surface
import java.io.File

/** Eden owns its CPU/GPU/audio threads; RetrOS retains the existing input, pause and display session. */
internal object NativeSwitch {
    init {System.loadLibrary("retros_switch")}
    external fun create(system: String,saves: String): Long
    external fun load(handle: Long,path: String)
    external fun option(handle: Long,key: String,value: String)
    external fun surface(handle: Long,surface: Surface?)
    external fun running(handle: Long,running: Boolean)
    external fun poll(handle: Long): Int
    external fun info(handle: Long): DoubleArray
    external fun input(handle: Long,buttons: Int,lx: Int,ly: Int,rx: Int,ry: Int,lt: Float,rt: Float)
    external fun volume(handle: Long,value: Float)
    external fun close(handle: Long)
    external fun settings(): String
}

internal class SwitchNativeBackend(private val context: Context): NativeBackend {
    override val asynchronous=true
    private var mask=0;private var axes=IntArray(4);private var left=0f;private var right=0f
    override fun create(library: String,system: String,saves: String): Long {
        require(library=="libretros_switch.so" && android.os.Build.VERSION.SDK_INT>=30) {"The built-in Switch core requires Android 11 or newer."}
        val root=File(context.filesDir,"native-system/switch").apply {check(mkdirs() || isDirectory)}
        NativeSwitchFiles.recover(root)
        val keys=File(root,"keys").apply {check(mkdirs() || isDirectory)}
        for(name in listOf("prod.keys","title.keys")) {
            val source=File(system,name);val target=File(keys,name)
            if(source.isFile) {require(source.length() in 1..8*1024*1024L);val bytes=source.readBytes()
                try {if(!target.isFile || digest(target.readBytes())!=digest(bytes))SessionStorage.atomic(target,bytes)}finally {bytes.fill(0)}}
        }
        return NativeSwitch.create(root.absolutePath,saves)
    }
    override fun load(handle: Long,path: String,data: ByteArray){require(data.isEmpty());NativeSwitch.load(handle,path)}
    override fun option(handle: Long,key: String,value: String)=NativeSwitch.option(handle,key,value)
    override fun info(handle: Long)=NativeSwitch.info(handle)
    override fun frame(handle: Long,audio: ShortArray): Int {NativeSwitch.input(handle,mask,axes[0],axes[1],axes[2],axes[3],left,right);return NativeSwitch.poll(handle)}
    override fun surface(handle: Long,surface: Surface?)=NativeSwitch.surface(handle,surface)
    override fun buttons(handle: Long,value: Int){mask=value}
    override fun analog(handle: Long,values: IntArray){require(values.size==4);axes=values.copyOf()}
    override fun triggers(handle: Long,left: Float,right: Float){this.left=left;this.right=right}
    override fun running(handle: Long,value: Boolean){if(!value){mask=0;axes=IntArray(4);left=0f;right=0f};NativeSwitch.running(handle,value)}
    override fun volume(handle: Long,value: Float)=NativeSwitch.volume(handle,value)
    override fun close(handle: Long)=NativeSwitch.close(handle)
    override fun saveState(handle: Long): ByteArray=throw IllegalStateException("Eden does not support save states. Use the game's own save function.")
    override fun loadState(handle: Long,bytes: ByteArray): Unit=throw IllegalStateException("Eden does not support save states.")
    override fun saveMemory(handle: Long,type: Int)=byteArrayOf()
    override fun loadMemory(handle: Long,type: Int,bytes: ByteArray){require(bytes.isEmpty())}
    override fun reset(handle: Long): Unit=throw IllegalStateException("Exit and reopen this game to restart it.")
}
