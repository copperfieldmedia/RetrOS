package org.retros.console

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.LibraryRepository
import org.retros.console.data.RetrosDatabase
import org.retros.console.emulator.LaunchResult
import org.retros.console.execution.dispatchAndRecordGameLaunch
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class GameLaunchHistoryTest {
    private lateinit var db: RetrosDatabase
    private lateinit var repo: LibraryRepository
    private val game = Game("game","Original title","gb",uri="content://fixture/game.gb")

    @Before fun prepare() {
        db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),RetrosDatabase::class.java).allowMainThreadQueries().build()
        repo=LibraryRepository(db)
    }
    @After fun close() { db.close() }

    @Test fun actualDispatchAtomicallyPersistsProviderAndPlayTime() = runBlocking {
        repo.importEntry(game)
        val result=dispatchAndRecordGameLaunch(game,"native:sameboy",repo) { LaunchResult.Dispatched("SameBoy") }
        assertEquals(LaunchResult.Dispatched("SameBoy"),result)
        val reopened=LibraryRepository(db)
        reopened.refresh()
        val recorded=reopened.games.value.single()
        assertEquals("native:sameboy",recorded.providerId)
        assertTrue(recorded.lastPlayed>0)
        assertEquals(game.copy(providerId=recorded.providerId,lastPlayed=recorded.lastPlayed,playCount=1),recorded)
    }

    @Test fun failureSetupAndInvalidSimulationNeverChangeAnExistingLibraryRow() = runBlocking {
        val played=game.copy(lastPlayed=42)
        repo.importEntry(played)
        listOf(LaunchResult.Failure("Offline"),LaunchResult.SetupRequired("retroarch"),LaunchResult.Simulated).forEach { result ->
            assertEquals(result,dispatchAndRecordGameLaunch(played,"native:sameboy",repo) { result })
            assertEquals(played,repo.games.value.single())
        }
        assertTrue(runCatching {dispatchAndRecordGameLaunch(played,"native:sameboy",repo) { error("Before dispatch") }}.isFailure)
        assertEquals(played,repo.games.value.single())
    }

    @Test fun pendingAndCancelledPreparationNeverPinOrMarkPlayed() = runBlocking {
        repo.importEntry(game)
        val launch=launch(start=CoroutineStart.UNDISPATCHED) {
            dispatchAndRecordGameLaunch(game,"native:sameboy",repo) { awaitCancellation() }
        }
        assertEquals(game,repo.games.value.single())
        launch.cancelAndJoin()
        repo.refresh()
        assertEquals(game,repo.games.value.single())
    }

    @Test fun failedHistoryWritePreservesActualDispatchWithBoundedWarning() = runBlocking {
        repo.importEntry(game)
        val warnings=mutableListOf<String>()
        val dispatched=LaunchResult.Dispatched("SameBoy")
        val result=dispatchAndRecordGameLaunch(game,"native:sameboy",repo,{warnings.add(it)}) {
            // Room can reopen a closed database; removing this isolated table forces real SQL failure.
            db.openHelper.writableDatabase.execSQL("DROP TABLE games")
            dispatched
        }
        assertSame(dispatched,result)
        assertEquals(listOf("Game opened, but play history and its provider preference could not be saved."),warnings)
        assertEquals(game,repo.games.value.single())
    }

    @Test fun metadataEditedWhileDispatchIsPendingSurvivesHistoryWrite() = runBlocking {
        repo.importEntry(game)
        val finishDispatch=CompletableDeferred<Unit>()
        val launch=async(start=CoroutineStart.UNDISPATCHED) {
            dispatchAndRecordGameLaunch(game,"native:sameboy",repo) {
                finishDispatch.await()
                LaunchResult.Dispatched("SameBoy")
            }
        }
        repo.update(game.id) {it.copy(title="Renamed",titleOverride=true,favourite=true,artwork="cover",artworkCredit="Artist",raGameId=123)}
        val edited=repo.games.value.single()
        assertEquals("",edited.providerId)
        assertEquals(0L,edited.lastPlayed)
        finishDispatch.complete(Unit)
        launch.await()
        val recorded=repo.games.value.single()
        assertEquals(edited.copy(providerId="native:sameboy",lastPlayed=recorded.lastPlayed,playCount=1),recorded)
        assertTrue(recorded.lastPlayed>0)
    }

    @Test fun explicitAndConcurrentProviderChoicesWinOverInFlightLaunch() = runBlocking {
        repo.importEntry(game)
        val finishDispatch=CompletableDeferred<Unit>()
        val launch=async(start=CoroutineStart.UNDISPATCHED) {
            dispatchAndRecordGameLaunch(game,"native:sameboy",repo) {
                finishDispatch.await()
                LaunchResult.Dispatched("SameBoy")
            }
        }
        repo.update(game.id) {it.copy(providerId="retroarch")}
        finishDispatch.complete(Unit)
        launch.await()
        assertEquals("retroarch",repo.games.value.single().providerId)
        val explicit=repo.games.value.single()
        dispatchAndRecordGameLaunch(explicit,"native:sameboy",repo) {LaunchResult.Dispatched("SameBoy")}
        assertEquals("retroarch",repo.games.value.single().providerId)
        repo.update(game.id) {it.copy(providerId="")}
        dispatchAndRecordGameLaunch(explicit,"native:sameboy",repo) {LaunchResult.Dispatched("SameBoy")}
        assertEquals("",repo.games.value.single().providerId)
    }

    @Test fun concurrentSystemCorrectionCannotPinAnIncompatibleProvider() = runBlocking {
        repo.importEntry(game)
        repo.update(game.id) {it.copy(systemId="gba",systemOverride=true)}
        dispatchAndRecordGameLaunch(game,"native:sameboy",repo) {LaunchResult.Dispatched("SameBoy")}
        val recorded=repo.games.value.single()
        assertEquals("gba",recorded.systemId)
        assertEquals("",recorded.providerId)
        assertTrue(recorded.systemOverride)
    }

    @Test fun cancellationAfterDispatchStillCommitsBehindConcurrentMetadataWrite() = runBlocking {
        repo.importEntry(game)
        val editing=CountDownLatch(1)
        val releaseEdit=CountDownLatch(1)
        val edit=async(Dispatchers.IO) {
            repo.update(game.id) {
                editing.countDown()
                check(releaseEdit.await(5,TimeUnit.SECONDS)) {"Timed out holding repository update"}
                it.copy(title="Edited during launch",titleOverride=true,favourite=true)
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) {editing.await(5,TimeUnit.SECONDS)})
            var dispatched=false
            val launch=launch(start=CoroutineStart.UNDISPATCHED) {
                dispatchAndRecordGameLaunch(game,"native:sameboy",repo) {
                    dispatched=true
                    LaunchResult.Dispatched("SameBoy")
                }
            }
            assertTrue(dispatched)
            // Mirrors MainActivity.onPause cancelling the launch while Room/its mutex suspends.
            launch.cancel()
            releaseEdit.countDown()
            launch.join()
            edit.await()
            val reopened=LibraryRepository(db)
            reopened.refresh()
            val recorded=reopened.games.value.single()
            assertEquals("native:sameboy",recorded.providerId)
            assertTrue(recorded.lastPlayed>0)
            assertEquals("Edited during launch",recorded.title)
            assertTrue(recorded.titleOverride)
            assertTrue(recorded.favourite)
        } finally {
            releaseEdit.countDown()
        }
    }

    @Test fun demoHistoryDoesNotCreateARealProviderPinAndDeletedEntriesStayDeleted() = runBlocking {
        val demo=game.copy(demo=true)
        repo.importEntry(demo)
        dispatchAndRecordGameLaunch(demo,"native:sameboy",repo) {LaunchResult.Simulated}
        assertEquals("",repo.games.value.single().providerId)
        assertTrue(repo.games.value.single().lastPlayed>0)
        repo.removeEntry(game.id)
        dispatchAndRecordGameLaunch(game,"native:sameboy",repo) {LaunchResult.Dispatched("SameBoy")}
        assertTrue(repo.games.value.isEmpty())
    }
}
