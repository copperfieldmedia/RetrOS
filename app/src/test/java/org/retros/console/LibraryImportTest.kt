package org.retros.console

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.LibraryRepository
import org.retros.console.data.RetrosDatabase
import org.retros.console.data.toGame
import org.retros.console.data.toRow
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** Real Room transactions; all library metadata and artwork paths are synthetic fixtures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], manifest=Config.NONE, application=android.app.Application::class)
class LibraryImportTest {
    private lateinit var db: RetrosDatabase
    private lateinit var repository: LibraryRepository

    @Before fun prepare() {
        db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), RetrosDatabase::class.java)
            .allowMainThreadQueries().build()
        repository=LibraryRepository(db)
    }

    @After fun cleanup() { db.close() }

    private fun steam(id: Int)=Game("steam:$id", "Store title $id", "pc", uri="steam://rungameid/$id", root="steam:76561198000000000", providerId="gamenative", added=id.toLong())
    private val unrelated=Game("local", "Local title", "snes", uri="content://fixture/game.sfc", root="content://fixture/root", favourite=true)

    private suspend fun seed(vararg games: Game) {
        db.games().saveAll(games.map { it.toRow() })
        repository.refresh()
    }

    @Test fun batchImportPreservesCustomizationAndOtherSources()=runBlocking {
        val custom=steam(100).copy(title="My edited title", titleOverride=true, favourite=true,
            artwork="/synthetic/cover.image", artworkCredit="User-supplied artwork", description="My notes",
            lastPlayed=123456L, added=42L, missing=true, raGameId=17)
        seed(custom, unrelated)
        repository.importEntries(listOf(steam(100), steam(101), steam(102)))
        val result=repository.games.value.associateBy { it.id }
        assertEquals(setOf("steam:100", "steam:101", "steam:102", "local"), result.keys)
        assertEquals(custom.copy(missing=false), result[custom.id])
        assertEquals(unrelated, result[unrelated.id])
        assertEquals(steam(101), result["steam:101"])
        assertEquals(steam(102), result["steam:102"])
    }

    @Test fun observersSeeOnlyTheCompleteImportedBatch()=runBlocking {
        seed(unrelated)
        val emissions=CopyOnWriteArrayList<Set<String>>()
        val collector=launch(Dispatchers.Unconfined, start=CoroutineStart.UNDISPATCHED) {
            repository.games.drop(1).collect { games -> emissions.add(games.map { it.id }.toSet()) }
        }
        try {
            val batch=(1..64).map(::steam)
            repository.importEntries(batch)
            val expected=batch.map { it.id }.toSet()+unrelated.id
            assertEquals(expected, repository.games.value.map { it.id }.toSet())
            assertEquals("Observers should not receive partially imported collections", listOf(expected), emissions.toList())
        } finally { collector.cancelAndJoin() }
    }

    @Test fun middleRowFailureRollsBackTheWholeBatchAndKeepsPublishedState()=runBlocking {
        val existing=steam(9001).copy(title="Preserved custom title", titleOverride=true, missing=true)
        seed(existing, unrelated)
        val before=repository.games.value.toSet()
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER reject_fixture_import BEFORE INSERT ON games
            WHEN NEW.id = 'steam:9002'
            BEGIN SELECT RAISE(ABORT, 'synthetic import failure'); END
        """.trimIndent())
        val failure=runCatching { repository.importEntries(listOf(steam(9001), steam(9002), steam(9003))) }.exceptionOrNull()
        assertNotNull("The real SQLite failure should reach the import caller", failure)
        assertEquals("No row from a failed batch may remain committed", before, db.games().all().map { it.toGame() }.toSet())
        assertEquals("The visible library must retain its previous complete state", before, repository.games.value.toSet())
    }
}
