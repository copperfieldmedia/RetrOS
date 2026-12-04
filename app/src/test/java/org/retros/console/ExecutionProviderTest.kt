package org.retros.console

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.CredentialReader
import org.retros.console.emulator.*
import org.retros.console.execution.*
import org.retros.console.model.Game
import org.retros.console.online.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
class ExecutionProviderTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    @Test fun installedStandaloneRuntimesArePreferredWithoutRemovingRetroArchFallback() {
        val packages=org.robolectric.Shadows.shadowOf(context.packageManager)
        fun install(name: String) = packages.installPackage(android.content.pm.PackageInfo().apply {
            packageName=name;versionName="fixture"
            applicationInfo=android.content.pm.ApplicationInfo().apply {packageName=name;enabled=true}
        })
        val registry=ExecutionRegistry(context,EmulatorRegistry(context))
        fun defaultFor(system: String)=registry.choices(Game("fixture","Fixture",system)).firstOrNull {it.installed}?.provider?.id
        install("com.retroarch")
        assertEquals("retroarch",defaultFor("psp"))
        install("org.ppsspp.ppsspp")
        install("org.dolphinemu.dolphinemu")
        assertEquals("ppsspp",defaultFor("psp"))
        assertEquals("dolphin",defaultFor("gamecube"))
        assertEquals("dolphin",defaultFor("wii"))
        assertEquals("retroarch",defaultFor("nes"))
        assertTrue(registry.choices(Game("fixture","Fixture","psp")).any {it.provider.id=="retroarch" && it.installed})
    }
    @Test fun gameNativeUsesObservedExportedContractAndTypedId() {
        val intent=ExternalContracts.gameNative("123")
        assertEquals("app.gamenative.LAUNCH_GAME",intent.action)
        assertEquals("app.gamenative/app.gamenative.MainActivity",intent.component!!.flattenToString())
        assertEquals(123,intent.getIntExtra("app_id",0));assertEquals("STEAM",intent.getStringExtra("game_source"))
        assertFalse(intent.hasExtra("exec_args"));assertFalse(intent.hasExtra("container_config"))
        listOf("-1","0","1;command","2147483648").forEach {assertThrows(IllegalArgumentException::class.java) {ExternalContracts.gameNative(it)}}
    }
    @Test fun nativeTargetsArePackagesNotFilePathsOrArbitraryIntents() {
        assertEquals("org.example.game",ExternalContracts.nativePackage(Game("a","Game","android",uri="android-app://org.example.game")))
        assertThrows(IllegalArgumentException::class.java) {ExternalContracts.nativePackage(Game("a","Game","android",uri="file:///private/game.exe"))}
    }
    @Test fun streamingProviderCanBeAddedWithoutChangingFrontendOrRetroCatalog()=runBlocking {
        val provider=object: GameExecutionProvider {
            override val descriptor=ExecutionDescriptor("fixture-stream","Fixture stream",ExecutionMode.STREAMING,"https://example.invalid",true)
            override fun supports(game: Game)=game.systemId=="stream"
            override fun availability(context: Context,game: Game)=ExecutionAvailability(descriptor,true,"fixture")
            override suspend fun launch(activity: Activity,request: GameLaunchRequest): LaunchResult=LaunchResult.Failure("Fixture: remote host is offline")
        }
        val registry=ExecutionRegistry(context,EmulatorRegistry(context),listOf(provider))
        val game=Game("remote","Remote game","stream",uri="fixture://host/game")
        assertEquals(ExecutionMode.STREAMING,registry.choices(game).single().provider.mode)
        assertEquals(LaunchResult.Failure("Fixture: remote host is offline"),registry.launch(Activity(),GameLaunchRequest(game),"fixture-stream"))
        assertTrue(registry.choices(Game("nes","NES","nes")).all {it.provider.mode==ExecutionMode.EMULATED})
    }
    @Test fun steamMetadataUsesOwnKeyAndNeverCreatesDownloadEntitlement()=runBlocking {
        var requested=""
        val transport=object: ApiTransport {override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String {requested=url;return """{"response":{"game_count":1,"games":[{"appid":123,"name":"Fixture PC title"}]}}"""}}
        val services=OnlineServices(transport,CredentialReader {when(it){"steam.key"->"fixture-key";"steam.steamid"->"76561198000000000";else->""}})
        val entry=services.steamLibrary().single()
        assertTrue(requested.startsWith("https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/"));assertTrue(requested.contains("key=fixture-key"))
        assertEquals("steam://rungameid/123",entry.uri);assertEquals("pc",entry.systemId);assertEquals("gamenative",entry.providerId)
        assertEquals("",entry.artwork);assertFalse(entry.demo)
    }
    @Test fun privateSteamLibraryReturnsActionableErrorInsteadOfWipingLibrary()=runBlocking {
        val transport=object: ApiTransport {override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long)="""{"response":{}}"""}
        val services=OnlineServices(transport,CredentialReader {if(it.endsWith("steamid"))"76561198000000000" else "fixture-key"})
        assertTrue(runCatching {services.steamLibrary()}.exceptionOrNull() is ServiceException)
    }
}
