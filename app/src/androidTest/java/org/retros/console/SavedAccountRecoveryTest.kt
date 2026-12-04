package org.retros.console

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.dsl.module
import org.retros.console.data.CredentialVault
import org.retros.console.online.*
import java.util.concurrent.atomic.AtomicInteger

/** Run in a fresh instrumentation process after the owner has saved live data.
 * Forces request failure inside this app without changing the phone's network,
 * reading account forms, or printing account/profile values. */
@RunWith(AndroidJUnit4::class)
class SavedAccountRecoveryTest {
    @Test fun coldStartupAndFailedRefreshKeepEncryptedSnapshots() {
        assumeTrue("Saved-account recovery requires explicit opt-in",
            InstrumentationRegistry.getArguments().getString("retros.persistence")=="true")
        val koin=GlobalContext.get()
        val vault=koin.get<CredentialVault>();val cache=koin.get<AchievementCache>()
        val profile=cache.profile()
        assertTrue("A previously verified profile snapshot exists",profile!=null)
        // The game ID is display metadata, never a credential or a URL.
        val gameId=runCatching {JSONObject(vault.read("ra_cache.progress")).getJSONArray("games").getJSONObject(0).getInt("gameId")}.getOrDefault(0)
        val savedProgress=cache.progress(gameId)
        assertTrue("A previously verified progress snapshot exists",gameId>0 && savedProgress!=null)
        val requests=AtomicInteger()
        val offline=object: ApiTransport {
            override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String {
                requests.incrementAndGet();throw ServiceException("Offline verification: request unavailable.")
            }
        }
        val replacement=module {single {OnlineServices(offline,vault)}}
        koin.loadModules(listOf(replacement))
        ActivityScenario.launch(MainActivity::class.java).use {scenario ->
            lateinit var vm: AppViewModel
            scenario.onActivity {vm=ViewModelProvider(it)[AppViewModel::class.java]}
            runBlocking {withTimeout(10000) {vm.ready.first {it}}}
            assertTrue("Cold startup restores the profile without a request",vm.profile.value==profile && requests.get()==0)
            scenario.onActivity {vm.refreshProfile()}
            runBlocking {withTimeout(10000) {while(requests.get()<1 || vm.busy.value)delay(25)}}
            assertTrue("Failed refresh keeps the saved profile",vm.profile.value==profile)
            scenario.onActivity {vm.progress(gameId)}
            runBlocking {withTimeout(10000) {while(requests.get()<2 || vm.busy.value)delay(25)}}
            assertTrue("Failed progress refresh keeps the matching saved set",vm.achievements.value==savedProgress)
            assertTrue("Profile timestamp remains unchanged",cache.profile()?.fetchedAt==profile?.fetchedAt)
            assertTrue("Progress timestamp remains unchanged",cache.progress(gameId)?.fetchedAt==savedProgress?.fetchedAt)
        }
    }
}
