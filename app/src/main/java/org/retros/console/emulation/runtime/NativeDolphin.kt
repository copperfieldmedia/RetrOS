package org.retros.console.emulation.runtime

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Official Dolphin owns its GPU/CPU threads and audio; the frontend owns navigation and saves. */
internal object NativeDolphin {
    init {System.loadLibrary("retros_dolphin")}
    external fun create(system: String,saves: String): Long
    external fun option(handle: Long,key: String,value: String)
    external fun inheritOption(handle: Long,key: String,fallback: String)
    external fun load(handle: Long,path: String)
    external fun surface(handle: Long,surface: Surface?)
    external fun running(handle: Long,running: Boolean)
    external fun poll(handle: Long): Int
    external fun achievementBanks(handle: Long): LongArray?
    external fun info(handle: Long): DoubleArray
    external fun pointer(handle: Long,x: Int,y: Int,pressed: Boolean)
    external fun input(handle: Long,buttons: Int,lx: Int,ly: Int,rx: Int,ry: Int,lt: Float,rt: Float)
    external fun volume(handle: Long,value: Float)
    external fun saveState(handle: Long): ByteArray
    external fun loadState(handle: Long,bytes: ByteArray)
    external fun reset(handle: Long)
    external fun flush(handle: Long)
    external fun close(handle: Long)
}

internal class DolphinNativeBackend(private val context: Context): NativeBackend {
    override val asynchronous=true
    private var mask=0
    private var axes=IntArray(4)
    private var leftTrigger=0f
    private var rightTrigger=0f
    private var output: Surface?=null
    override fun create(library: String,system: String,saves: String): Long {
        require(library=="libretros_dolphin.so")
        return NativeDolphin.create(DolphinAssets.prepare(context).absolutePath,saves)
    }
    override fun option(handle: Long,key: String,value: String)=NativeDolphin.option(handle,key,value)
    override fun inheritOption(handle: Long,key: String,fallback: String)=NativeDolphin.inheritOption(handle,key,fallback)
    override fun load(handle: Long,path: String,data: ByteArray){require(data.isEmpty());NativeDolphin.load(handle,path)}
    override fun info(handle: Long)=NativeDolphin.info(handle)
    override fun frame(handle: Long,audio: ShortArray): Int {NativeDolphin.input(handle,mask,axes[0],axes[1],axes[2],axes[3],leftTrigger,rightTrigger);return NativeDolphin.poll(handle)}
    override fun pointer(handle: Long,x: Int,y: Int,pressed: Boolean)=NativeDolphin.pointer(handle,x,y,pressed)
    override fun triggers(handle: Long,left: Float,right: Float){leftTrigger=left;rightTrigger=right}
    override fun buttons(handle: Long,value: Int){mask=value}
    override fun analog(handle: Long,values: IntArray){require(values.size==4);axes=values.copyOf()}
    override fun surface(handle: Long,surface: Surface?){output=surface;NativeDolphin.surface(handle,surface)}
    override fun running(handle: Long,value: Boolean){if(!value){mask=0;axes=IntArray(4);leftTrigger=0f;rightTrigger=0f};NativeDolphin.running(handle,value)}
    override fun volume(handle: Long,value: Float)=NativeDolphin.volume(handle,value)
    override fun saveState(handle: Long)=NativeDolphin.saveState(handle)
    override fun loadState(handle: Long,bytes: ByteArray)=NativeDolphin.loadState(handle,bytes)
    override fun saveMemory(handle: Long,type: Int): ByteArray {if(type==0)NativeDolphin.flush(handle);return byteArrayOf()}
    override fun loadMemory(handle: Long,type: Int,bytes: ByteArray){require(bytes.isEmpty()) {"Dolphin manages its memory cards separately."}}
    override fun reset(handle: Long)=NativeDolphin.reset(handle)
    override fun close(handle: Long){output=null;NativeDolphin.close(handle)}
    override fun preview(handle: Long): IntArray {
        check(Looper.myLooper()!=Looper.getMainLooper())
        val surface=output?.takeIf {it.isValid} ?: return intArrayOf()
        val aspect=info(handle)[2].takeIf {it.isFinite() && it>0} ?: (4.0/3.0)
        val width=320;val height=(width/aspect).toInt().coerceIn(1,320)
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        val latch=CountDownLatch(1);val lock=Any();var result=PixelCopy.ERROR_UNKNOWN;var abandoned=false
        // Copy only the game Surface, excluding the Compose pause overlay.
        try {
            PixelCopy.request(surface,bitmap,{status->synchronized(lock){
                if(abandoned)bitmap.recycle() else {result=status;latch.countDown()}
            }},Handler(Looper.getMainLooper()))
        }catch(_: IllegalArgumentException){bitmap.recycle();return intArrayOf()}
        if(!latch.await(2,TimeUnit.SECONDS))synchronized(lock){
            if(latch.count>0){abandoned=true;return intArrayOf()} // The late callback releases its bitmap.
        }
        try {
            if(result!=PixelCopy.SUCCESS)return intArrayOf()
            val pixels=IntArray(width*height);bitmap.getPixels(pixels,0,width,0,0,width,height)
            return intArrayOf(width,height)+pixels
        }finally {bitmap.recycle()}
    }
}

/** Immutable upstream system resources, extracted into a versioned app-private folder. */
internal object DolphinAssets {
    private const val PIN="44a1e006d172b426c489581ee1c362b82438438d"
    @Synchronized fun prepare(context: Context): File {
        val root=File(context.filesDir,"native-system/dolphin-$PIN")
        val ready=File(root,".complete")
        if(ready.isFile && ready.readText()==PIN)return root
        check(root.mkdirs() || root.isDirectory)
        val inventory=org.json.JSONObject(context.assets.open("dolphin-system-manifest.json").bufferedReader().use {it.readText()})
        require(inventory.getString("commit")==PIN)
        val files=inventory.getJSONObject("files");require(files.length() in 1..20000)
        val allowed=files.keys().asSequence().toSet()
        var total=0L;val seen=mutableSetOf<String>()
        java.util.zip.ZipInputStream(context.assets.open("dolphin-system.zip")).use {zip->
            while(true) {
                val entry=zip.nextEntry ?: break
                val name=entry.name;require(name.length<=512 && !entry.isDirectory && name in allowed && seen.add(name))
                require(!name.startsWith('/') && '\\' !in name && ':' !in name && name.split('/').none {it==".." || it.isBlank()})
                val target=File(root,name);require(target.canonicalPath.startsWith(root.canonicalPath+File.separator))
                val bytes=NativeContent.readBounded(zip,16*1024*1024);total+=bytes.size;require(total<=128L*1024*1024)
                require(digest(bytes)==files.getString(name)) {"A Dolphin system resource failed verification."}
                target.parentFile!!.mkdirs();SessionStorage.atomic(target,bytes);zip.closeEntry()
            }
        }
        require(seen.size==files.length()) {"Dolphin system resources are incomplete."}
        SessionStorage.atomic(ready,PIN.toByteArray());return root
    }
}
