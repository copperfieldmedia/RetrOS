package org.retros.console

import android.app.Application
import android.content.Intent
import android.os.Looper
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.retros.console.model.Game
import org.retros.console.online.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** Exercise real queue/service ownership, with deterministic network/adoption barriers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@OptIn(ExperimentalCoroutinesApi::class)
class ArtworkLifecycleTest {
    private class Memory : ScrapeCheckpoint {
        @Volatile var saved: ScrapeBatch?=null
        override fun read()=saved
        override fun write(batch: ScrapeBatch) {saved=batch}
    }
    private val original=Game("first","Super Mario World","snes")
    private val candidate=ArtworkCandidate("1","Super Mario World","thegamesdb","https://cdn.thegamesdb.net/test.png",systemId="snes")

    @After fun cleanKoin() {stopKoin()}

    @Test fun cancellingAdoptionMustFinishBeforeQueueReplacementOrAnotherWorker()=runTest {
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        var games=listOf(original)
        var applies=0
        val backend=object : ScrapeBackend {
            override suspend fun check(provider: String) {}
            override suspend fun game(id: String)=games.find {it.id==id}
            override suspend fun search(provider: String,title: String,system: String)=listOf(candidate)
            override fun alreadyApplied(game: Game,batch: String)=game.artwork=="batch:$batch"
            override suspend fun apply(game: Game,candidate: ArtworkCandidate,batch: String): Boolean {
                applies++
                withContext(NonCancellable) {
                    entered.complete(Unit)
                    release.await()
                    games=games.map {if(it.id==game.id)it.copy(artwork="batch:$batch") else it}
                }
                return true
            }
        }
        val queue=BatchArtwork(backend,Memory())
        queue.prepare(games,"snes","thegamesdb",false)
        val originalId=queue.progress.value.id
        val worker=queue.start(this)
        runCurrent()
        assertTrue(entered.isCompleted)
        val pausing=launch {queue.pause()}
        runCurrent()
        assertTrue(worker.isCancelled)
        assertFalse("Adoption is still in its commit section",worker.isCompleted)
        assertFalse(pausing.isCompleted)
        assertSame("Resume must not create a second worker during cancellation",worker,queue.start(this))
        val replacement=listOf(original.copy(id="second"))
        assertTrue("A new queue must wait for the adoption barrier",runCatching {queue.prepare(replacement,"snes","thegamesdb",false)}.exceptionOrNull() is IllegalArgumentException)
        assertEquals(originalId,queue.progress.value.id)
        assertEquals(1,applies)
        release.complete(Unit)
        pausing.join()
        assertTrue(worker.isCompleted)
        assertNotEquals("running",queue.progress.value.status)
        games=replacement
        queue.prepare(games,"snes","thegamesdb",false)
        queue.start(this).join()
        assertNotEquals(originalId,queue.progress.value.id)
        assertEquals(listOf("second"),queue.progress.value.items.map {it.id})
        assertEquals("Applied",queue.progress.value.items.single().result)
        assertEquals(2,applies)
    }

    @Test fun duplicateServiceStartsStopUsingLatestStartIdAfterTheSingleWorkerCompletes() {
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        val finished=CompletableDeferred<Unit>()
        val memory=Memory()
        val checkpoint=object : ScrapeCheckpoint {
            override fun read()=memory.read()
            override fun write(batch: ScrapeBatch) {
                memory.write(batch)
                if(batch.status=="complete")finished.complete(Unit)
            }
        }
        val backend=object : ScrapeBackend {
            override suspend fun check(provider: String) {entered.complete(Unit);release.await()}
            override suspend fun game(id: String)=original
            override suspend fun search(provider: String,title: String,system: String)=emptyList<ArtworkCandidate>()
            override suspend fun apply(game: Game,candidate: ArtworkCandidate,batch: String): Boolean=error("No match must not download")
            override fun alreadyApplied(game: Game,batch: String)=false
        }
        val batch=BatchArtwork(backend,checkpoint)
        batch.prepare(listOf(original),"snes","thegamesdb",false)
        startKoin {modules(module {single {batch}})}
        val controller=Robolectric.buildService(ArtworkService::class.java).create()
        val service=controller.get()
        try {
            service.onStartCommand(Intent(service,ArtworkService::class.java),0,41)
            runBlocking {withTimeout(5_000) {entered.await()}}
            service.onStartCommand(Intent(service,ArtworkService::class.java),0,42)
            release.complete(Unit)
            runBlocking {withTimeout(5_000) {finished.await()}}
            val shadow=shadowOf(service)
            val deadline=System.nanoTime()+5_000_000_000L
            while(!shadow.isStoppedBySelf && System.nanoTime()<deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.yield()
            }
            assertTrue("Completed work must stop its foreground service",shadow.isStoppedBySelf)
            assertEquals("Android rejects stopSelfResult for an older start ID",42,shadow.stopSelfResultId)
            assertEquals("complete",batch.progress.value.status)
            assertEquals(1,batch.progress.value.done)
        } finally {release.complete(Unit);controller.destroy()}
    }
}
