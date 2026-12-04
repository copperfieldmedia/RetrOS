package org.retros.console
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.emulator.*
import org.retros.console.model.Game
import org.retros.console.theme.ThemeSpec
import org.retros.console.online.*
import org.retros.console.data.CredentialReader
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class IntegrationContractTest {
    @Test fun themeRoundTripsAndRejectsInvalidSchemas() {
        for(t in ThemeSpec.presets) assertEquals(t,ThemeSpec.parse(t.json()))
        assertThrows(Exception::class.java) {ThemeSpec.parse(ThemeSpec().json().replace("\"version\": 1","\"version\": 2"))}
        assertThrows(Exception::class.java) {ThemeSpec.parse(ThemeSpec().json().replace("#4DE4FF","red"))}
        assertThrows(Exception::class.java) {ThemeSpec.parse(ThemeSpec().json().replace("0.45","99"))}
    }
    private val uri="content://com.android.externalstorage.documents/tree/primary%3AROMs/document/primary%3AROMs%2FGame%20One.iso"
    @Test fun ppssppReceivesDocumentUriAndReadGrant() {
        val p=ProviderCatalog.all.first {it.id=="ppsspp"};val i=LaunchContracts.intent(p,Game("g","Game","psp",uri=uri),emptyMap())
        assertEquals("android.intent.action.VIEW",i.action)
        assertEquals(uri,i.data.toString())
        assertFalse(i.hasExtra("org.ppsspp.ppsspp.Args")) // Warm 1.20.4 must not interpret command arguments as a filename.
        assertEquals("org.ppsspp.ppsspp.PpssppActivity",i.component!!.className)
        assertTrue(i.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(uri,i.clipData!!.getItemAt(0).uri.toString())
    }
    @Test fun retroarchGetsFullCorePathAndRejectsCloudUris() {
        val p=ProviderCatalog.all.first {it.id=="retroarch64"}
        val i=LaunchContracts.intent(p,Game("g","Game","snes",uri=uri),emptyMap())
        assertEquals("/data/data/com.retroarch.aarch64/cores/snes9x_libretro_android.so",i.getStringExtra("LIBRETRO"))
        assertThrows(IllegalArgumentException::class.java) {LaunchContracts.intent(p,Game("g","Game","snes",uri="content://cloud/item/1"),emptyMap())}
        assertNull(LaunchContracts.externalPath(Uri.parse("content://com.android.externalstorage.documents/document/primary%3A..%2Fsecret")))
    }
    @Test fun pcEngineCartridgesUseSuperGrafxCapableCoreWithoutChangingCdOrCustomChoice() {
        val provider=ProviderCatalog.all.first {it.id=="retroarch64"}
        for(extension in listOf("pce","sgx")) {
            val system=org.retros.console.model.Systems.detect("Game.$extension")
            val game=Game("g","Game",system,uri=uri.substringBeforeLast("Game%20One.iso")+"Game.$extension")
            val intent=LaunchContracts.intent(provider,game,emptyMap())
            assertEquals("/data/data/com.retroarch.aarch64/cores/mednafen_supergrafx_libretro_android.so",intent.getStringExtra("LIBRETRO"))
            assertEquals("/data/data/com.retroarch.aarch64/cores/custom_pce_libretro_android.so",LaunchContracts.intent(provider,game,mapOf("core_pcengine" to "custom_pce")).getStringExtra("LIBRETRO"))
        }
        assertEquals("/data/data/com.retroarch.aarch64/cores/mednafen_pce_fast_libretro_android.so",LaunchContracts.intent(provider,Game("cd","CD","pcecd",uri=uri),emptyMap()).getStringExtra("LIBRETRO"))
    }
    private class FakeTransport(var payload: String): ApiTransport {
        var lastUrl="";var headers=emptyMap<String,String>();var ttl=0L
        override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String {lastUrl=url;this.headers=headers;ttl=ttlSeconds;return payload}
    }
    private val credentials=CredentialReader {if(it.endsWith("username"))"Test User" else "test-key-only"}
    @Test fun steamGridSearchEncodesTitleAndUsesBearerHeader()=runBlocking {
        val http=FakeTransport("""{"success":true,"data":[{"id":12,"name":"A/B & C"}]}""")
        val results=OnlineServices(http,credentials).search("steamgriddb","A/B & C","snes")
        assertEquals("12",results.single().id);assertEquals("A/B & C",http.lastUrl.toHttpUrl().pathSegments.last());assertEquals("Bearer test-key-only",http.headers["Authorization"]);assertFalse(http.lastUrl.contains("test-key-only"))
    }
    @Test fun screenScraperIncludesDeveloperAndUserAuthentication()=runBlocking {
        val http=FakeTransport("""{"response":{"jeux":[{"id":"9","noms":[{"region":"us","text":"Test"}],"medias":[{"type":"box-2D","region":"us","url":"https://www.screenscraper.fr/test.png"}]}]}}""")
        val result=OnlineServices(http,credentials).search("screenscraper","Test","snes").single()
        assertEquals("Test",result.title);assertTrue(result.imageUrl.startsWith("https://"));assertEquals("4",http.lastUrl.toHttpUrl().queryParameter("systemeid"));assertEquals("test-key-only",http.lastUrl.toHttpUrl().queryParameter("devpassword"));assertEquals("Test User",http.lastUrl.toHttpUrl().queryParameter("ssid"))
    }
    @Test fun theGamesDbParsesNestedArtworkAndPlatform()=runBlocking {
        val http=FakeTransport("""{"code":200,"data":{"games":[{"id":53,"game_title":"Test","platform":18,"overview":"Story"}]},"include":{"boxart":{"base_url":{"medium":"https://cdn.thegamesdb.net/images/medium/"},"data":{"53":[{"side":"front","filename":"cover.jpg"}]}},"platform":{"data":{"18":{"name":"Genesis"}}}}}""")
        val result=OnlineServices(http,credentials).search("thegamesdb","Test","megadrive").single()
        assertEquals("https://cdn.thegamesdb.net/images/medium/cover.jpg",result.imageUrl);assertEquals("Genesis",result.system)
    }
    @Test fun screenScraperRegionalNamesAndCoversStillRequireOneExactPlatformMatch()=runBlocking {
        val http=FakeTransport("""{"response":{"jeux":[{"id":"9","noms":[{"region":"jp","text":"Regional Original"},{"region":"eu","text":"Regional Title"}],"systeme":{"id":"4"},"medias":[{"type":"box-2D","region":"jp","url":"https://www.screenscraper.fr/jp.png"}]}]}}""")
        val candidate=OnlineServices(http,credentials).search("screenscraper","Regional Original","snes").single()
        val game=Game("g","Regional Original","snes")
        assertEquals("https://www.screenscraper.fr/jp.png",candidate.imageUrl)
        assertTrue(ArtworkMatching.choose(game,listOf(candidate)) is ArtworkMatching.Match.Selected)
        assertTrue(ArtworkMatching.choose(game,listOf(candidate.copy(systemId="nes"))) is ArtworkMatching.Match.Review)
        assertTrue(ArtworkMatching.choose(game,listOf(candidate,candidate.copy(id="10"))) is ArtworkMatching.Match.Review)
        assertEquals(ArtworkMatching.Match.NoMatch,ArtworkMatching.choose(game.copy(title="Regional Original 2"),listOf(candidate)))
    }
    @Test fun screenScraperMissingSystemDoesNotAccidentallyMapToAndroid()=runBlocking {
        val http=FakeTransport("""{"response":{"jeux":[{"id":"9","noms":[{"region":"us","text":"Test"}]}]}}""")
        val candidate=OnlineServices(http,credentials).search("screenscraper","Test","snes").single()
        assertEquals("",candidate.systemId)
        assertTrue(ArtworkMatching.choose(Game("g","Test","android"),listOf(candidate)) is ArtworkMatching.Match.Review)
    }
    @Test fun screenScraperPrefersWesternCoverEvenWhenJapaneseCoverAppearsFirst()=runBlocking {
        val http=FakeTransport("""{"response":{"jeux":[{"id":"9","noms":[{"region":"us","text":"Test"}],"systeme":{"id":"4"},"medias":[{"type":"box-2D","region":"jp","url":"https://www.screenscraper.fr/jp.png"},{"type":"box-2D","region":"us","url":"https://www.screenscraper.fr/us.png"}]}]}}""")
        assertEquals("https://www.screenscraper.fr/us.png",OnlineServices(http,credentials).search("screenscraper","Test","snes").single().imageUrl)
    }
    @Test fun screenScraperEmptyObjectGetsOneBroaderSearchButNoFuzzyAdoption()=runBlocking {
        val queries=mutableListOf<String>()
        val transport=object: ApiTransport {
            override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String {
                queries+=url.toHttpUrl().queryParameter("recherche").orEmpty()
                return if(queries.size==1) """{"response":{"jeux":[{}]}}""" else """{"response":{"jeux":[{"id":"9","noms":[{"region":"us","text":"90 Minutes - European Prime Goal"}],"systeme":{"id":"4"},"medias":[{"type":"box-2D","region":"eu","url":"https://www.screenscraper.fr/cover.png"}]}]}}"""
            }
        }
        val matches=OnlineServices(transport,credentials).search("screenscraper","90 Minutes European Prime Goal","snes")
        assertEquals(listOf("90 Minutes European Prime Goal","90 Minutes"),queries)
        assertEquals(1,matches.size)
        assertTrue(ArtworkMatching.choose(Game("g","90 Minutes European Prime Goal","snes"),matches) is ArtworkMatching.Match.Selected)
        assertEquals(ArtworkMatching.Match.NoMatch,ArtworkMatching.choose(Game("g","90 Minutes European Prime Goal 2","snes"),matches))
    }
    @Test fun achievementsDistinguishLockedSoftcoreAndHardcore()=runBlocking {
        val http=FakeTransport("""{"Title":"Test","NumAwardedToUser":1,"NumAchievements":2,"Achievements":{"1":{"ID":1,"Title":"One","Points":5,"DateEarned":"2026-01-01","DateEarnedHardcore":"2026-01-01"},"2":{"ID":2,"Title":"Two","Points":10}}}""")
        val p=OnlineServices(http,credentials).progress(10);assertEquals(2,p.total);assertTrue(p.achievements.first().hardcore);assertFalse(p.achievements.last().earned);assertEquals(60,http.ttl)
    }
    @Test fun missingCredentialsNeverSendRequests()=runBlocking {
        val http=FakeTransport("{}");var failed=false
        try {OnlineServices(http,CredentialReader {""}).profile()} catch(e: ServiceException) {failed=true}
        assertTrue(failed);assertEquals("",http.lastUrl)
    }
}
