package org.retros.console

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.data.*
import org.retros.console.frontend.HomeCollections
import org.retros.console.model.Game
import java.io.File

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class HomePlaytimeTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    @Test fun clockExcludesPausesAndDoesNotTrustWallClock() {
        var now=100L;val clock=PlaytimeClock {now}
        now=500;assertEquals(0,clock.milliseconds())
        clock.active(true);now=1500;assertEquals(1000,clock.milliseconds())
        clock.active(false);now=9000;assertEquals(1000,clock.milliseconds())
        clock.active(true);now=9500;clock.active(false);assertEquals(1500,clock.milliseconds())
    }
    @Test fun cumulativeImportIsIdempotentAndSurvivesRescan()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,RetrosDatabase::class.java).build()
        val root=File(context.cacheDir,"time-${System.nanoTime()}").apply {mkdirs()}
        try {
            val repo=LibraryRepository(db);val game=Game("g","Game","gb",uri="content://games/a",root="root",relativePath="a.gb",sha256="hash")
            repo.importEntry(game);repo.recordPlayed(game)
            val id="12345678-1234-1234-1234-123456789abc";val file=File(root,"$id.json")
            fun checkpoint(ms: Long,closed: Boolean=false){file.writeText(JSONObject().put("session",id).put("game","g").put("milliseconds",ms).put("closed",closed).toString())}
            checkpoint(60000);repo.collectPlaytime(root);repo.collectPlaytime(root);assertEquals(60000,repo.games.value.single().playedMillis)
            checkpoint(65000,true);repo.collectPlaytime(root);assertFalse(file.exists())
            checkpoint(65000,true);repo.collectPlaytime(root);assertEquals(65000,repo.games.value.single().playedMillis)
            repo.commitScan("root",listOf(game.copy(id="rescanned")));assertEquals(65000,repo.games.value.single().playedMillis);assertEquals(1,repo.games.value.single().playCount)
        }finally {db.close();root.deleteRecursively()}
    }
    @Test fun realVersionOneDatabaseMigratesWithoutLosingUserData()=runBlocking {
        val name="migration-${System.nanoTime()}.db";val file=context.getDatabasePath(name);file.parentFile!!.mkdirs()
        val fields=listOf("id","title","systemId","uri","root","relativePath","sha256","artwork","artworkCredit","description","providerId")
        val numbers=listOf("size","modified","added","lastPlayed","favourite","missing","demo","systemOverride","titleOverride","raGameId")
        SQLiteDatabase.openOrCreateDatabase(file,null).use {old->
            old.execSQL("CREATE TABLE games ("+fields.joinToString {"`$it` TEXT NOT NULL"}+","+numbers.joinToString {"`$it` INTEGER NOT NULL"}+",PRIMARY KEY(id))")
            old.execSQL("INSERT INTO games VALUES ("+(fields+numbers).joinToString {"?"}+")",arrayOf<Any>("g","Kept","gb","content://game","root","gb/game.gb","hash","cover","credit","description","native:sameboy",123,456,789,999,1,0,0,1,1,42))
            old.version=1
        }
        val db=Room.databaseBuilder(context,RetrosDatabase::class.java,name).addMigrations(RetrosDatabase.MIGRATION_1_2,RetrosDatabase.MIGRATION_2_3,RetrosDatabase.MIGRATION_3_4).build()
        try {val repo=LibraryRepository(db);repo.refresh();val game=repo.games.value.single();assertEquals("cover",game.artwork);assertEquals("credit",game.artworkCredit);assertTrue(game.favourite);assertEquals(999,game.lastPlayed);assertEquals(0,game.playedMillis);assertEquals(0,game.playCount)}
        finally {db.close();context.deleteDatabase(name)}
    }
    @Test fun homeUsesAvailableGamesAndMeasuredTime() {
        val a=Game("a","A","gb",lastPlayed=12,playedMillis=6000,favourite=true)
        val b=Game("b","B","gb",lastPlayed=15,playedMillis=12000)
        val rows=HomeCollections.from(listOf(a,b,b.copy(id="missing",missing=true,lastPlayed=99)))
        assertEquals(listOf("b","a"),rows.recent.map {it.id});assertEquals(listOf("a"),rows.favourites.map {it.id});assertEquals(listOf("b","a"),rows.most.map {it.id})
    }
}
