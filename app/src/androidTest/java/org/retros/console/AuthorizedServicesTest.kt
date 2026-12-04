package org.retros.console

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.CredentialVault
import org.retros.console.online.*
import java.io.File

/** Explicit, opt-in device checks. Credentials and returned account data stay on
 * the device; no account forms are opened and no library entries are modified.
 * Run only after the account owner has finished private entry:
 * -e class org.retros.console.AuthorizedServicesTest -e retros.live ra,thegamesdb
 */
@RunWith(AndroidJUnit4::class)
class AuthorizedServicesTest {
    private fun enabled(provider: String) {
        assumeTrue("Live verification requires explicit provider selection",
            provider in InstrumentationRegistry.getArguments().getString("retros.live","").split(','))
    }
    private fun verify(provider: String, block: suspend ()->Unit) {
        enabled(provider)
        try {runBlocking {block()}}
        catch(failure: AssertionError) {throw failure}
        catch(failure: Exception) {
            // Never include a cause/URL/JSON/account value in instrumentation output.
            fail("$provider live verification failed (${failure.javaClass.simpleName}). Use Test connection in the app for guidance.")
        }
    }
    @Test fun retroAchievementsProfileProgressAndEncryptedSnapshot() = verify("ra") {
        val koin=GlobalContext.get()
        val services=koin.get<OnlineServices>()
        val profile=services.profile(true)
        assertTrue("Profile has a display identity",profile.username.isNotBlank())
        val gameId=profile.recent.firstOrNull {it.id>0}?.id
            ?: services.raGames("nes").firstOrNull()?.first
        assertNotNull("An achievement set is available",gameId)
        val progress=services.progress(gameId!!)
        assertTrue("Progress matches requested game",progress.gameId==gameId)
        assertTrue("Progress has a title and valid totals",progress.gameTitle.isNotBlank() && progress.total>=0 && progress.earned in 0..progress.total)
        val cache=koin.get<AchievementCache>();cache.save(profile);cache.save(progress)
        val reopened=AchievementCache(koin.get<CredentialVault>())
        assertTrue("Encrypted profile survives repository recreation",profile==reopened.profile())
        // Very large sets are intentionally online-only; normal sets must persist.
        if(progress.achievements.size<100) assertTrue("Encrypted progress survives repository recreation",progress==reopened.progress(gameId))
    }
    @Test fun screenScraperSearchAndCoverDownload()=artwork("screenscraper")
    @Test fun theGamesDbSearchAndCoverDownload()=artwork("thegamesdb")
    @Test fun steamGridDbSearchAndCoverDownload()=artwork("steamgriddb")
    private fun artwork(provider: String)=verify(provider) {
        val koin=GlobalContext.get();val services=koin.get<OnlineServices>()
        services.test(provider)
        val matches=services.search(provider,"Super Mario Bros","nes")
        assertTrue("Provider returns title matches",matches.isNotEmpty())
        var cover: ArtworkCandidate?=null
        for(match in matches.take(3)) {
            cover=services.images(match).firstOrNull {it.imageUrl.isNotBlank()}
            if(cover!=null)break
        }
        assertNotNull("Provider returns cover artwork",cover)
        assertTrue("Cover includes attribution",cover!!.credit.isNotBlank())
        val directory=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,"live-verification").apply {mkdirs()}
        val file=File.createTempFile("cover-",".image",directory)
        try {
            koin.get<WebTransport>().artwork(cover!!.imageUrl,file)
            assertTrue("Validated cover bytes were saved",file.length()>0)
        } finally {file.delete()}
    }
}
