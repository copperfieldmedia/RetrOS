package org.retros.console

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.model.Game
import org.retros.console.online.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class BatchArtworkTest {
    private val game=Game("one","Super Mario World (USA)","snes")
    private fun cover(title: String="Super Mario World",system: String="snes",id: String="1")=ArtworkCandidate(id,title,"thegamesdb","https://cdn.thegamesdb.net/cover.png",systemId=system)
    private class Memory: ScrapeCheckpoint {var value: ScrapeBatch?=null;override fun read()=value;override fun write(batch: ScrapeBatch) {value=batch}}
    private class Backend(var games: List<Game>,var result: List<ArtworkCandidate>): ScrapeBackend {
        var searches=0;var applies=0;var failure: Exception?=null;var block=false;var reject=false
        override suspend fun check(provider: String) {}
        override suspend fun game(id: String)=games.find {it.id==id}
        override suspend fun search(provider: String,title: String,system: String): List<ArtworkCandidate> {searches++;failure?.let {throw it};if(block)awaitCancellation();return result}
        override suspend fun apply(game: Game,candidate: ArtworkCandidate,batch: String): Boolean {applies++;if(reject)return false;games=games.map {if(it.id==game.id)it.copy(artwork="batch:$batch") else it};return true}
        override fun alreadyApplied(game: Game,batch: String)=game.artwork=="batch:$batch"
    }
    @Test fun onlyExactTitleAndConsoleCanApply() {
        assertTrue(ArtworkMatching.choose(game,listOf(cover())) is ArtworkMatching.Match.Selected)
        assertTrue(ArtworkMatching.choose(game,listOf(cover(system="gba"))) is ArtworkMatching.Match.Review)
        assertTrue(ArtworkMatching.choose(game,listOf(cover().copy(systemId="",system=""))) is ArtworkMatching.Match.Review)
        assertEquals(ArtworkMatching.Match.NoMatch,ArtworkMatching.choose(game,listOf(cover(title="Super Mario World 2"))))
        assertTrue(ArtworkMatching.choose(game,listOf(cover(),cover(id="2"))) is ArtworkMatching.Match.Review)
        assertEquals(ArtworkMatching.Match.NoCover,ArtworkMatching.choose(game,listOf(cover().copy(imageUrl=""))))
        assertEquals("The Legend of Zelda",ArtworkMatching.searchTitle("Legend of Zelda, The (USA) (En,Fr) (Rev 1)"))
        assertEquals("Game (Hack)",ArtworkMatching.searchTitle("Game (Hack) (USA)"))
    }
    @Test fun missingOnlyScopePreservesExistingOtherSystemsAndDemo()=runTest {
        val games=listOf(game,game.copy(id="art",artwork="old"),game.copy(id="gba",systemId="gba"),game.copy(id="missing",missing=true),game.copy(id="demo",demo=true))
        val backend=Backend(games,listOf(cover()));val batch=BatchArtwork(backend,Memory())
        batch.prepare(games,"snes","thegamesdb",false);batch.start(this).join()
        assertEquals(1,batch.progress.value.items.size);assertEquals(1,backend.applies);assertEquals("complete",batch.progress.value.status)
        assertEquals("old",backend.games.first {it.id=="art"}.artwork)
    }
    @Test fun rateLimitStopsQueueAndPersistedRetryPreventsImmediateRequests()=runTest {
        val backend=Backend(listOf(game,game.copy(id="two")),listOf(cover())).apply {failure=ServiceException("quota",ServiceFailure.RATE_LIMIT,90_000)}
        val checkpoint=Memory();val batch=BatchArtwork(backend,checkpoint) {1000}
        batch.prepare(backend.games,"snes","thegamesdb",false);batch.start(this).join()
        assertEquals(1,backend.searches);assertEquals("paused",batch.progress.value.status);assertEquals(90_000,batch.progress.value.retryAt)
        val restarted=BatchArtwork(backend,checkpoint) {2000};restarted.start(this).join();assertEquals(1,backend.searches)
        backend.failure=null;BatchArtwork(backend,checkpoint) {100_000}.start(this).join();assertEquals(2,backend.applies)
    }
    @Test fun authenticationAndNetworkFailuresPauseWithoutAdvancing()=runTest {
        for(reason in listOf(ServiceFailure.AUTH,ServiceFailure.NETWORK)) {
            val backend=Backend(listOf(game),listOf(cover())).apply {failure=ServiceException("fixture",reason)}
            val batch=BatchArtwork(backend,Memory());batch.prepare(backend.games,"snes","thegamesdb",false);batch.start(this).join()
            assertEquals("paused",batch.progress.value.status);assertEquals(0,batch.progress.value.done);assertEquals(1,backend.searches)
        }
    }
    @Test fun pauseAndRepeatedStartKeepOnlyOneWorkerAndResume()=runTest {
        val backend=Backend(listOf(game),listOf(cover())).apply {block=true};val batch=BatchArtwork(backend,Memory())
        batch.prepare(backend.games,"snes","thegamesdb",false)
        val first=batch.start(this);assertSame(first,batch.start(this));runCurrent();assertEquals(1,backend.searches)
        batch.pause();assertEquals("paused",batch.progress.value.status);assertEquals(0,batch.progress.value.done)
        backend.block=false;batch.start(this).join();assertEquals(1,backend.applies)
    }
    @Test fun libraryChangesAndRejectedAdoptionNeverOverwrite()=runTest {
        val backend=Backend(listOf(game),listOf(cover()));val batch=BatchArtwork(backend,Memory())
        batch.prepare(backend.games,"snes","thegamesdb",true)
        backend.games=listOf(game.copy(artwork="user-selected"));batch.start(this).join();assertEquals(0,backend.searches)
        batch.prepare(backend.games,"snes","thegamesdb",true);backend.reject=true;batch.start(this).join()
        assertTrue(batch.progress.value.items.single().result.startsWith("Skipped"));assertEquals("user-selected",backend.games.single().artwork)
    }
    @Test fun crashAfterArtworkCommitIsReconciledWithoutAnotherDownload()=runTest {
        val backend=Backend(listOf(game),listOf(cover()));val checkpoint=Memory();val batch=BatchArtwork(backend,checkpoint)
        batch.prepare(backend.games,"snes","thegamesdb",true)
        backend.games=listOf(game.copy(artwork="batch:${batch.progress.value.id}"))
        BatchArtwork(backend,checkpoint).start(this).join();assertEquals(0,backend.searches);assertEquals("Applied",checkpoint.value!!.items.single().result)
    }
    @Test fun checkpointRestoresPausedQueueAndContainsNoResponseSecrets() {
        val file=File.createTempFile("scrape-checkpoint",".json")
        try {
            val checkpoint=FileScrapeCheckpoint(file)
            checkpoint.write(ScrapeBatch("id","snes","thegamesdb",items=listOf(ScrapeItem(game.id,game.title,"")),status="running",retryAt=90000))
            val restored=checkpoint.read()!!;assertEquals("paused",restored.status);assertEquals(90000,restored.retryAt)
            assertFalse(file.readText().contains("imageUrl"));assertEquals(game.title,restored.items.single().title)
        } finally {file.delete()}
    }
    @Test fun missingScreenScraperTitlesCannotBecomeExactMatchesAndMalformedListsPause()=runTest {
        var response="""{"response":{"jeux":[{"id":"1","systeme":{"id":"4"},"medias":[{"type":"box-2D","region":"us","url":"https://www.screenscraper.fr/image.png"}]}]}}"""
        val transport=object: ApiTransport {override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long)=response}
        val service=OnlineServices(transport,org.retros.console.data.CredentialReader {"fixture"})
        val candidate=service.search("screenscraper",game.title,game.systemId).single()
        assertTrue(candidate.title.isBlank());assertFalse(ArtworkMatching.choose(game,listOf(candidate)) is ArtworkMatching.Match.Selected)
        response="""{"error":"provider allowance reached"}"""
        var failed=false
        try {service.search("screenscraper",game.title,game.systemId)} catch(e: ServiceException) {failed=true}
        assertTrue(failed)
    }
}
