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
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class NativeSessionFailureTest {
    @Test fun failedStateAndFailedRollbackCannotRunQueuedSaveResetOrFinalRamFlush()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val core=NativeRuntime.manifest(context).cores.first {it.id=="sameboy"}
        // Synthetic content for the injected backend, not a playable/emulation fixture.
        val bytes=ByteArray(256){it.toByte()}
        val content=Uri.parse("content://org.retros.tests/failure.gb")
        org.robolectric.Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(content){bytes.inputStream()}
        val game="fault-test-${System.nanoTime()}"
        val store=SessionStorage(File(context.filesDir,"native-saves"),game,core.id,core.version,commit=core.commit,contentHash=digest(bytes))
        store.write("state",byteArrayOf(7),0);store.write("ram",byteArrayOf(3))
        val before=store.directory.walkTopDown().filter {it.isFile}.associate {it.relativeTo(store.directory).path to digest(it.readBytes())}
        val entered=CountDownLatch(1);val proceed=CountDownLatch(1)
        val backend=object: FakeBackend() {
            var attempts=0
            override fun loadState(handle: Long,bytes: ByteArray){if(attempts++==0){entered.countDown();check(proceed.await(5,TimeUnit.SECONDS))};throw IllegalStateException("Injected partial mutation")}
        }
        val session=NativeSession(context,core,game,content,"gb",emptyMap(),{},backend,{_,_->SilentAudio()})
        try {
            withTimeout(5000){session.status.first {it.ready}}
            session.load(session.savedStates.value.single().request());assertTrue(entered.await(5,TimeUnit.SECONDS))
            session.save(1);session.reset();session.exit();proceed.countDown()
            withTimeout(5000){session.status.first {it.closed}}
            assertNotNull(session.status.value.error)
            assertEquals(1,backend.stateReads);assertEquals(0,backend.resets);assertEquals(0,backend.ramReads)
            assertEquals(before,store.directory.walkTopDown().filter {it.isFile}.associate {it.relativeTo(store.directory).path to digest(it.readBytes())})
        }finally{proceed.countDown();session.exit()}
    }
    private open class FakeBackend: NativeBackend {
        var stateReads=0;var ramReads=0;var resets=0
        override fun create(library: String,system: String,saves: String)=1L
        override fun option(handle: Long,key: String,value: String){}
        override fun load(handle: Long,path: String,data: ByteArray){}
        override fun info(handle: Long)=doubleArrayOf(160.0,144.0,160.0/144.0,59.7275,48000.0)
        override fun frame(handle: Long,audio: ShortArray)=0
        override fun buttons(handle: Long,value: Int){}
        override fun surface(handle: Long,surface: Surface?){}
        override fun saveState(handle: Long): ByteArray {stateReads++;return byteArrayOf(1)}
        override fun loadState(handle: Long,bytes: ByteArray){}
        override fun saveMemory(handle: Long,type: Int): ByteArray {ramReads++;return byteArrayOf(99)}
        override fun loadMemory(handle: Long,type: Int,bytes: ByteArray){}
        override fun reset(handle: Long){resets++}
        override fun close(handle: Long){}
    }
    private class SilentAudio: NativeAudioSink {
        override val failure: String?=null
        override val underruns=AtomicInteger()
        override fun offer(samples: ShortArray,size: Int){}
        override fun play(){}
        override fun pause(){}
        override fun close(){}
    }
}
