package org.retros.console

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.PrivateValueStore
import org.retros.console.online.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=Application::class)
class AchievementCacheTest {
    private class Values: PrivateValueStore {
        val data=mutableMapOf<String,String>()
        override fun read(name: String)=data[name].orEmpty()
        override fun write(name: String,value: String) {data[name]=value}
        override fun clear(prefix: String) {data.keys.removeAll {it.startsWith("$prefix.")}}
    }
    private fun game(id: Int)=AchievementProgress(id,"Fixture $id",1,2,listOf(
        Achievement(1,"Earned","A test",5,true,true),Achievement(2,"Locked","B test",10,false,false)),1234)
    @Test fun displayDataSurvivesRepositoryRecreationAndKeepsItsTimestamp() {
        val store=Values();val cache=AchievementCache(store)
        val profile=RaProfile("Fixture",20,"5",listOf(org.retros.console.online.RaRecentGame(7,"Fixture game")),30,1234)
        cache.save(profile);cache.save(game(7))
        assertEquals(profile,AchievementCache(store).profile())
        assertEquals(game(7),AchievementCache(store).progress(7))
        assertNull(AchievementCache(store).progress(8))
    }
    @Test fun profileArtAwardsAndLegacySnapshotsSurviveOffline() {
        val json=org.json.JSONObject("""{"User":"Demo","TotalPoints":20,"RecentlyPlayed":[{"GameID":7,"Title":"Game","ConsoleName":"Nintendo 64","ImageBoxArt":"/Images/00012.png"}],"Awarded":{"7":{"NumAchieved":1,"NumPossibleAchievements":8}},"RecentAchievements":{"7":{"91":{"ID":91,"GameID":7,"GameTitle":"Game","Title":"First race","BadgeName":"00536","HardcoreAchieved":"1","DateAwarded":"2026-12-02 12:20:00","Points":5}}}}""")
        val p=AchievementMedia.profile(json,"Demo")
        assertEquals(RaRecentGame(7,"Game","Nintendo 64","/Images/00012.png",1,8),p.recent.single())
        val a=p.recentAwards.single().achievement
        assertTrue(a.hardcore);assertEquals("https://media.retroachievements.org/Badge/00536_lock.png",AchievementMedia.badge(a.badge,false))
        assertNull(AchievementMedia.cover("https://somewhere.invalid/image.png"))
        val store=Values();val cache=AchievementCache(store)
        cache.save(p);assertEquals(p,cache.profile())
        store.data["ra_cache.profile"]="""{"schema":1,"username":"Demo","points":20,"rank":"—","softcorePoints":0,"fetchedAt":10,"recent":[{"id":7,"title":"Game"}]}"""
        assertEquals(1,cache.profile()!!.mediaVersion);assertEquals("Game",cache.profile()!!.recent.single().title)
    }
    @Test fun accountChangeClearRemovesOnlyCachedDisplayData() {
        val store=Values();store.data["ra.key"]="fixture-secret";store.data["steam.key"]="other-fixture"
        val cache=AchievementCache(store);cache.save(game(7));cache.save(RaProfile("Fixture",1,"1",emptyList()))
        assertFalse(store.data["ra_cache.progress"]!!.contains("fixture-secret"))
        cache.clear()
        assertNull(cache.profile());assertNull(cache.progress(7));assertEquals("fixture-secret",store.read("ra.key"));assertEquals("other-fixture",store.read("steam.key"))
    }
    @Test fun cacheEvictsOldSetsAndReplacesARefreshedSet() {
        val store=Values();val cache=AchievementCache(store)
        for(id in 1..20)cache.save(game(id))
        assertNull(cache.progress(4));assertEquals(game(5),cache.progress(5))
        val refreshed=game(5).copy(earned=2,fetchedAt=9999);cache.save(refreshed)
        assertEquals(refreshed,cache.progress(5))
        cache.save(game(21));assertNull(cache.progress(6));assertNotNull(cache.progress(5))
    }
    @Test fun corruptOrFutureCacheDoesNotPreventOfflineStartup() {
        val store=Values();val cache=AchievementCache(store)
        for(value in listOf("not json","{\"schema\":2}","x".repeat(512*1024+1))) {
            store.data["ra_cache.profile"]=value;store.data["ra_cache.progress"]=value
            assertNull(cache.profile());assertNull(cache.progress(1))
        }
    }
    @Test fun oversizedSetsAreOnlineOnlyWithoutEvictingOtherSavedGames() {
        val store=Values();val cache=AchievementCache(store)
        cache.save(game(1));cache.save(game(2))
        cache.save(game(2).copy(achievements=List(2001) {game(2).achievements.first().copy(id=it)}))
        assertNull(cache.progress(2));assertEquals(game(1),cache.progress(1))
        cache.save(game(3).copy(achievements=List(300) {game(3).achievements.first().copy(id=it,description="\u754c".repeat(2000))}))
        assertNull(cache.progress(3));assertEquals(game(1),cache.progress(1))
        assertTrue(store.read("ra_cache.progress").toByteArray(Charsets.UTF_8).size<=512*1024)
    }
}
