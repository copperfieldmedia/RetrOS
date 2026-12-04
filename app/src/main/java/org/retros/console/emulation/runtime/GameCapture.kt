package org.retros.console.emulation.runtime

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*

/** PixelCopy captures the native game surface across both software and hardware renderers. */
internal class GameCapture(private val ctx:Context,private val recordingChanged:(Boolean)->Unit={},private val notify:(String)->Unit) {
    private val worker=HandlerThread("RetrOS capture").apply{start()}
    private val handler=Handler(worker.looper)
    private val main=Handler(Looper.getMainLooper())
    private var recording:Recording?=null
    @Volatile var recordingAudio=false;private set
    private val queued=AtomicInteger()
    private fun message(text:String){main.post{notify(text)}}
    fun screenshot(surface:Surface,w:Int,h:Int,title:String) {
        if(!surface.isValid || w<=0 || h<=0)return
        handler.post {
            val bitmap=Bitmap.createBitmap(w.coerceAtMost(3840),h.coerceAtMost(2160),Bitmap.Config.ARGB_8888)
            try{PixelCopy.request(surface,bitmap,{result->
                try{check(result==PixelCopy.SUCCESS);val dest=File.createTempFile("screenshot-",".png",ctx.cacheDir)
                    try{dest.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};publish(dest,title,false);message("Screenshot saved to Pictures/RetrOS.")}
                    finally{dest.delete()}
                }catch(_:Exception){message("Screenshot could not be saved.")}finally{bitmap.recycle()}
            },handler)}catch(_:Exception){bitmap.recycle();message("Game screen unavailable.")}
        }
    }
    fun toggle(surface:Surface,w:Int,h:Int,title:String,rate:Int){
        handler.post {
            if(recording!=null){stop();return@post}
            if(!surface.isValid || w<2 || h<2){message("Game screen unavailable.");return@post}
            val scale=min(1.0,min(640.0/w,480.0/h))
            val width=max(16,(w*scale).toInt()/2*2);val height=max(16,(h*scale).toInt()/2*2)
            val file=File.createTempFile("game-recording-",".mp4",ctx.cacheDir)
            try {
                val r=Recording(file,title,surface,width,height,rate)
                recording=r;r.open();if(rate>0)r.audio(ShortArray(4096));recordingAudio=rate>0;recordingChanged(true);message("Recording started.");frame(r)
            }catch(_:Exception){recording?.release();recording=null;recordingAudio=false;recordingChanged(false);file.delete();message("The video encoder could not start.")}
        }
    }
    fun audio(samples:ShortArray,count:Int){
        if(!recordingAudio || count<=0 || queued.get()>=12)return
        val copy=samples.copyOf(min(count,samples.size));queued.incrementAndGet()
        handler.post{try{recording?.audio(copy)}catch(_:Exception){stop()}finally{queued.decrementAndGet()}}
    }
    private fun frame(r:Recording){
        if(recording!==r)return
        if(!r.surface.isValid){stop();return}
        try{PixelCopy.request(r.surface,r.image,{result->
            if(recording!==r)return@request
            try{if(result==PixelCopy.SUCCESS)r.video() else if(++r.misses>24){stop();return@request}
                handler.postDelayed({frame(r)},35)
            }catch(_:Exception){stop()}
        },handler)}catch(_:Exception){stop()}
    }
    fun finish(){handler.post{stop()}}
    fun close(){handler.post{stop();worker.quitSafely()}}
    private fun stop(){
        val r=recording ?: return;recording=null;recordingAudio=false;recordingChanged(false)
        val ok=runCatching {r.end()}.isSuccess
        r.release()
        try{check(ok && r.frames>0 && r.file.length()>0);publish(r.file,r.title,true);message("Video saved to Movies/RetrOS.")}
        catch(_:Exception){message("Recording could not be completed.")}finally{r.file.delete()}
    }
    private fun publish(src:File,title:String,video:Boolean){
        val folder=if(video)Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val name=title.replace(Regex("[^\\p{L}\\p{N} _-]"),"").take(72)+"-"+System.currentTimeMillis()+if(video)".mp4" else ".png"
        if(Build.VERSION.SDK_INT<29){src.copyTo(File(ctx.getExternalFilesDir(folder),name));return}
        val collection=if(video)MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values=ContentValues().apply {put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,if(video)"video/mp4" else "image/png");put(MediaStore.MediaColumns.RELATIVE_PATH,"$folder/RetrOS");put(MediaStore.MediaColumns.IS_PENDING,1)}
        val resolver=ctx.contentResolver;val u=requireNotNull(resolver.insert(collection,values))
        try{resolver.openOutputStream(u)!!.use {out->src.inputStream().use{it.copyTo(out)}};values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);resolver.update(u,values,null,null)}
        catch(e:Exception){resolver.delete(u,null,null);throw e}
    }
    private class Recording(val file:File,val title:String,val surface:Surface,val w:Int,val h:Int,val rate:Int) {
        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);private val pixels=IntArray(w*h)
        private val start=System.nanoTime();var frames=0;var misses=0
        private var videoCodec:MediaCodec?=null;private var audioCodec:MediaCodec?=null;private var muxer:MediaMuxer?=null
        private var vt=-1;private var at=-1;private var started=false;private var audioSamples=0L
        private data class Packet(val video:Boolean,val bytes:ByteArray,val ts:Long,val flags:Int)
        private val pending=mutableListOf<Packet>()
        fun open(){
            muxer=MediaMuxer(file.path,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val v=MediaFormat.createVideoFormat("video/avc",w,h).apply {setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);setInteger(MediaFormat.KEY_BIT_RATE,2_400_000);setInteger(MediaFormat.KEY_FRAME_RATE,24);setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,2)}
            videoCodec=MediaCodec.createEncoderByType("video/avc").also {it.configure(v,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);it.start()}
            if(rate>0){val a=MediaFormat.createAudioFormat("audio/mp4a-latm",rate,2).apply {setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);setInteger(MediaFormat.KEY_BIT_RATE,128000)}
                audioCodec=MediaCodec.createEncoderByType("audio/mp4a-latm").also {it.configure(a,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);it.start()}}
        }
        fun video(){
            misses=0;val c=videoCodec!!;val idx=c.dequeueInputBuffer(0)
            if(idx>=0){
                image.getPixels(pixels,0,w,0,0,w,h)
                val frame=requireNotNull(c.getInputImage(idx));val plane=frame.planes
                val buffers=plane.map {it.buffer};val row=plane.map {it.rowStride};val pixel=plane.map{it.pixelStride}
                for(y in 0 until h)for(x in 0 until w){
                    val color=pixels[y*w+x];val r=(color shr 16) and 255;val g=(color shr 8) and 255;val b=color and 255
                    buffers[0].put(y*row[0]+x*pixel[0],(((66*r+129*g+25*b+128) shr 8)+16).coerceIn(0,255).toByte())
                    if(x%2==0 && y%2==0){
                        buffers[1].put(y/2*row[1]+x/2*pixel[1],(((-38*r-74*g+112*b+128) shr 8)+128).coerceIn(0,255).toByte())
                        buffers[2].put(y/2*row[2]+x/2*pixel[2],(((112*r-94*g-18*b+128) shr 8)+128).coerceIn(0,255).toByte())}
                }
                frame.close();c.queueInputBuffer(idx,0,w*h*3/2,(System.nanoTime()-start)/1000,0);frames++
            }
            drain(c,true)
        }
        fun audio(data:ShortArray){
            val c=audioCodec ?: return;var offset=0
            while(offset<data.size){val index=c.dequeueInputBuffer(0);if(index<0)break
                val b=c.getInputBuffer(index)!!.apply{clear();order(java.nio.ByteOrder.LITTLE_ENDIAN)}
                val n=min(b.remaining()/4*2,data.size-offset);b.asShortBuffer().put(data,offset,n)
                c.queueInputBuffer(index,0,n*2,audioSamples*1000000/rate,0);audioSamples+=n/2;offset+=n;drain(c,false)
            }
        }
        private fun packet(p:Packet){
            val info=MediaCodec.BufferInfo().apply {set(0,p.bytes.size,p.ts,p.flags)}
            muxer!!.writeSampleData(if(p.video)vt else at,ByteBuffer.wrap(p.bytes),info)
        }
        private fun drain(c:MediaCodec,video:Boolean,wait:Long=0):Boolean{
            val info=MediaCodec.BufferInfo()
            while(true){val i=c.dequeueOutputBuffer(info,wait)
                if(i==MediaCodec.INFO_TRY_AGAIN_LATER)return false
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    val t=muxer!!.addTrack(c.outputFormat);if(video)vt=t else at=t
                    if(!started && vt>=0 && (rate==0 || at>=0)){muxer!!.start();started=true;pending.forEach(::packet);pending.clear()}
                }else if(i>=0){
                    if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0){
                        val b=c.getOutputBuffer(i)!!;b.position(info.offset);val bytes=ByteArray(info.size);b.get(bytes)
                        val p=Packet(video,bytes,info.presentationTimeUs,info.flags)
                        if(started)packet(p) else {require(pending.size<240);pending.add(p)}
                    }
                    c.releaseOutputBuffer(i,false);if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)return true
                }
            }
        }
        fun end(){
            if(rate>0 && audioSamples==0L)audio(ShortArray(2048))
            for((codec,vid) in listOf(videoCodec to true,audioCodec to false)){val c=codec ?: continue
                var index=c.dequeueInputBuffer(10000);if(index<0){drain(c,vid);index=c.dequeueInputBuffer(10000)}
                if(index>=0)c.queueInputBuffer(index,0,0,if(vid)(System.nanoTime()-start)/1000 else audioSamples*1000000/rate,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                val until=SystemClock.elapsedRealtime()+1500;while(SystemClock.elapsedRealtime()<until && !drain(c,vid,10000)){}
            }
            check(started);muxer!!.stop();started=false
        }
        fun release(){for(c in listOf(videoCodec,audioCodec)){runCatching{c?.stop()};runCatching{c?.release()}};runCatching{muxer?.release()}}
    }
}
