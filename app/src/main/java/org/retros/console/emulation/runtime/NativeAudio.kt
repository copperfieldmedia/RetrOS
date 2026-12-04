package org.retros.console.emulation.runtime

import android.media.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Bounded audio sink. Neither a full device buffer nor a route change blocks retro_run. */
internal class NativeAudio(private val rate: Int,private val latencyMs: Int=64): NativeAudioSink {
    private class Packet {val data=ShortArray(32768);var size=0}
    private val pending=ArrayBlockingQueue<Packet>(6)
    private val free=ArrayBlockingQueue<Packet>(8).apply {repeat(8){add(Packet())}}
    private val open=AtomicBoolean(true)
    private val playing=AtomicBoolean(false)
    private val reset=AtomicInteger()
    @Volatile private var volume=1f
    override val underruns=AtomicInteger()
    val dropped=AtomicInteger()
    @Volatile override var failure: String?=null;private set
    private val thread=Thread(::write,"RetrOS audio").apply {start()}
    override fun offer(samples: ShortArray,size: Int) {
        require(size in 0..32768)
        if(!open.get() || !playing.get() || size==0)return
        val packet=free.poll() ?: pending.poll()?.also {dropped.incrementAndGet()} ?: return
        samples.copyInto(packet.data,endIndex=size);packet.size=size
        if(!pending.offer(packet)){free.offer(packet);dropped.incrementAndGet()}
    }
    override fun play(){playing.set(true)}
    override fun pause(){playing.set(false);reset.incrementAndGet();var packet=pending.poll();while(packet!=null){free.offer(packet);packet=pending.poll()}}
    override fun close(){open.set(false);playing.set(false);thread.interrupt()}
    override fun volume(value: Float){volume=value.coerceIn(0f,1f)}
    private fun create(): AudioTrack {
        val minimum=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT)
        require(minimum>0)
        return AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(bufferBytes(rate,latencyMs,minimum)).setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build().also {check(it.state==AudioTrack.STATE_INITIALIZED)}
    }
    private fun write() {
        var track: AudioTrack?=null;var active=false;var resetSeen=0;var appliedVolume=-1f;var previousUnderruns=0L
        try {
            track=create()
            while(open.get()) {
                if(appliedVolume!=volume){track!!.setVolume(volume);appliedVolume=volume}
                val wanted=playing.get()
                if(resetSeen!=reset.get()){track!!.pause();track.flush();active=false;resetSeen=reset.get()}
                if(wanted!=active){if(wanted)track!!.play() else {track!!.pause();track.flush()};active=wanted}
                val packet=pending.poll(10,TimeUnit.MILLISECONDS) ?: continue
                try {
                    var offset=0
                    while(open.get() && playing.get() && resetSeen==reset.get() && offset<packet.size) {
                        val written=track!!.write(packet.data,offset,packet.size-offset,AudioTrack.WRITE_NON_BLOCKING)
                        when {
                            written>0 -> offset+=written
                            written==0 -> Thread.sleep(2)
                            written==AudioTrack.ERROR_DEAD_OBJECT -> {previousUnderruns+=track.underrunCount;track.release();track=create();appliedVolume=-1f;active=false;break}
                            else -> error("Audio device failed")
                        }
                    }
                    underruns.set((previousUnderruns+track!!.underrunCount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }finally{free.offer(packet)}
            }
        }catch(_: InterruptedException){if(open.get())failure="Audio output was interrupted."}
        catch(e: Exception){
            android.util.Log.w("RetrOSAudio","Audio output failed at ${rate} Hz and ${latencyMs} ms.",e)
            failure="The audio route could not be opened. Pause and retry the game."
        }
        finally{runCatching {track?.pause();track?.flush();track?.release()}}
    }

    internal companion object {
        fun bufferBytes(rate: Int,latencyMs: Int,minimum: Int): Int {
            // Android requires whole stereo PCM16 frames, including at a core's nonstandard rate.
            val framesForLatency=(rate.toLong()*latencyMs+999)/1000
            val deviceFrames=(minimum.toLong()+3)/4
            return Math.toIntExact(maxOf(framesForLatency,deviceFrames)*4)
        }
    }
}
