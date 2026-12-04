package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class NativeSessionStateTest {
    private suspend fun fixture(backend: Backend,initial: ((SessionStorage)->String)?=null): Pair<NativeSession,SessionStorage> {
        val c=ApplicationProvider.getApplicationContext<Context>()
        val core=NativeRuntime.manifest(c).cores.first {it.id=="sameboy"}
        val id="state-test-${System.nanoTime()}";val bytes=byteArrayOf(1,2,3)
        val uri=Uri.parse("content://org.retros.test/$id.gb")
        shadowOf(c.contentResolver).registerInputStreamSupplier(uri){bytes.inputStream()}
        val store=SessionStorage(File(c.filesDir,"native-saves"),id,core.id,core.version,commit=core.commit,contentHash=digest(bytes))
        val request=initial?.invoke(store)
        NativeSessionGuard(File(c.filesDir,"native-session-health"),core.id).retry()
        val session=NativeSession(c,core,id,uri,"gb",emptyMap(),{},backend,{_,_->Audio()},initialState=request)
        withTimeout(5000){session.status.first {it.ready || it.closed}}
        return session to store
    }
    @Test fun plainExitKeepsBatteryButCreatesNoState()=runBlocking {
        val backend=Backend()
        val (session,store)=fixture(backend)
        session.exit();session.exit();withTimeout(5000){session.status.first {it.closed}}
        assertEquals(1,backend.closeCount.get())
        assertNull(store.read("state",99));assertArrayEquals(byteArrayOf(7),store.read("ram")!!.bytes)
    }
    @Test fun saveAndExitCreatesResumeEvenWhenPreviewCaptureFails()=runBlocking {
        val (session,store)=fixture(Backend())
        session.saveAndExit();withTimeout(5000){session.status.first {it.closed}}
        assertArrayEquals(byteArrayOf(3,4),store.read("state",99)!!.bytes)
        assertEquals("Resume",session.savedStates.value.single().title)
    }
    @Test fun selectedStateInitializesTheCoreBeforeRestoringWithoutPlayingAudio()=runBlocking {
        val backend=Backend()
        val (session,_)=fixture(backend) {store->
            store.saveState(4,byteArrayOf(8,9),intArrayOf(),"Checkpoint")
            StateGallery.list(File(ApplicationProvider.getApplicationContext<Context>().filesDir,"native-saves"),store.gameId).single().request()
        }
        assertArrayEquals(byteArrayOf(8,9),backend.loaded)
        assertTrue(backend.prepared)
        assertEquals(0,backend.frames)
        session.exit();withTimeout(5000){session.status.first {it.closed}}
        Unit
    }
    @Test fun incompatibleResumeNeverLoadsOrOverwritesTheExistingState()=runBlocking {
        val backend=Backend()
        val (session,store)=fixture(backend) {s->
            s.saveState(2,byteArrayOf(8,9),intArrayOf(),"Keep")
            val entry=StateGallery.list(File(ApplicationProvider.getApplicationContext<Context>().filesDir,"native-saves"),s.gameId).single()
            org.json.JSONObject(entry.request()).put("commit","b".repeat(40)).toString()
        }
        withTimeout(5000){session.status.first {it.closed}}
        assertNotNull(session.status.value.error);assertNull(backend.loaded)
        assertArrayEquals(byteArrayOf(8,9),store.read("state",2)!!.bytes);assertNull(store.read("ram"))
    }
    @Test fun liveRestoreOnlySignalsSuccessAfterTheCoreAcceptsTheSelectedState()=runBlocking {
        val backend=Backend().apply {prepared=true}
        val (session,_)=fixture(backend)
        try {
            session.pause();session.save(3)
            val saved=withTimeout(5000){session.savedStates.first {it.isNotEmpty()}}.single()
            suspend fun restore(request:String):Boolean {
                val result=kotlinx.coroutines.CompletableDeferred<Boolean>()
                session.load(request){result.complete(it)}
                return withTimeout(5000) {
                    while(!result.isCompleted){shadowOf(android.os.Looper.getMainLooper()).idle();kotlinx.coroutines.delay(5)}
                    result.await()
                }
            }
            assertFalse(restore(org.json.JSONObject(saved.request()).put("slot",4).toString()))
            assertTrue(session.status.value.paused)
            assertNull(backend.loaded)
            assertEquals(0,session.videoTimeline.value)
            assertTrue(restore(saved.request()))
            assertArrayEquals(byteArrayOf(3,4),backend.loaded)
            assertEquals(1,session.videoTimeline.value)
        }finally{session.exit();withTimeout(5000){session.status.first {it.closed}}}
    }
    @Test fun savingImmediatelyAfterRestoreUsesTheLoadedPreviewBeforeAnotherFrame()=runBlocking {
        val pixels=intArrayOf(2,1,0xffff0000.toInt(),0xff00ff00.toInt())
        val (session,store)=fixture(Backend()) {s->
            s.saveState(4,byteArrayOf(8,9),pixels,"Checkpoint")
            StateGallery.list(File(ApplicationProvider.getApplicationContext<Context>().filesDir,"native-saves"),s.gameId).single().request()
        }
        try {
            session.save(5)
            withTimeout(5000){session.savedStates.first {states->states.any {it.slot==5}}}
            assertArrayEquals(pixels,store.previewForPayload(store.read("state",5)!!.bytes))
        }finally{session.exit();withTimeout(5000){session.status.first {it.closed}}}
    }
    @Test fun pauseRetainsPreviewWhenTheSurfaceLaterBecomesUnavailable()=runBlocking {
        val pixels=intArrayOf(2,1,0xffff0000.toInt(),0xff00ff00.toInt())
        val backend=Backend().apply {previewPixels=pixels}
        val (session,store)=fixture(backend)
        try {
            session.pause();session.save(0)
            withTimeout(5000){session.savedStates.first {states->states.any {it.slot==0}}}
            assertEquals(1,backend.captures.get())
            backend.previewPixels=null
            session.save(1)
            withTimeout(5000){session.savedStates.first {states->states.any {it.slot==1}}}
            assertArrayEquals(pixels,store.previewForPayload(store.read("state",1)!!.bytes))
            assertEquals(1,backend.captures.get())
        }finally{session.exit();withTimeout(5000){session.status.first {it.closed}}}
    }
    private class Backend: NativeBackend {
        val closeCount=AtomicInteger()
        var loaded: ByteArray?=null;var frames=0;var prepared=false
        @Volatile var previewPixels: IntArray?=null
        val captures=AtomicInteger()
        override fun create(library: String,system: String,saves: String)=1L
        override fun option(handle: Long,key: String,value: String){}
        override fun load(handle: Long,path: String,data: ByteArray){}
        override fun info(handle: Long)=doubleArrayOf(160.0,144.0,160.0/144,60.0,48000.0)
        override fun frame(handle: Long,audio: ShortArray): Int {frames++;return 0}
        override fun buttons(handle: Long,value: Int){}
        override fun surface(handle: Long,surface: Surface?){}
        override fun saveState(handle: Long)=byteArrayOf(3,4)
        override fun preview(handle: Long): IntArray {captures.incrementAndGet();return previewPixels ?: error("No surface")}
        override fun prepareRestore(handle: Long){prepared=true}
        override fun loadState(handle: Long,bytes: ByteArray){check(prepared);loaded=bytes}
        override fun saveMemory(handle: Long,type: Int)=if(type==0)byteArrayOf(7) else byteArrayOf()
        override fun loadMemory(handle: Long,type: Int,bytes: ByteArray){}
        override fun reset(handle: Long){}
        override fun close(handle: Long){closeCount.incrementAndGet()}
    }
    private class Audio: NativeAudioSink {
        override val failure: String?=null
        override val underruns=AtomicInteger()
        override fun offer(samples: ShortArray,size: Int){}
        override fun play(){}
        override fun pause(){}
        override fun close(){}
    }
}
