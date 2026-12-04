package org.retros.console.emulation.runtime

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.retros.console.BuildConfig
import org.retros.console.data.SettingsRepository
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.retros.console.emulation.settings.HostSettingsLayers
import org.retros.console.emulation.settings.HostSettingsPatch
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowBinder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeControlProviderTest {
    private val provider = NativeControlProvider()
    private val token = "11111111-1111-1111-1111-111111111111"
    private val unknownToken = "22222222-2222-2222-2222-222222222222"
    private val repositoryRequests = AtomicInteger()

    private class RepositoryAccessBlocked : IllegalStateException("Repository access reached")

    @Before fun prepare() {
        ShadowBinder.setCallingUid(Process.myUid())
        NativeLaunchSessions.end(unknownToken)
        NativeLaunchSessions.register(token, "sameboy", "local-game-id")
        stopKoin()
        // A lazy trap proves rejection happens before even resolving a repository. It never writes.
        startKoin {
            modules(module {
                factory<SettingsRepository> {
                    repositoryRequests.incrementAndGet()
                    throw RepositoryAccessBlocked()
                }
            })
        }
    }

    @Test fun retiredOrDifferentLaunchCannotRecreateItsGameTask() {
        fun owns(game:String)=provider.call("ownsLaunch",token,Bundle().apply {putString("core","sameboy");putString("game",game)}).getBoolean("current")
        assertTrue(owns("local-game-id"));assertFalse(owns("another-game"))
        NativeLaunchSessions.end(token)
        assertFalse(owns("local-game-id"))
    }

    @After fun cleanup() {
        NativeLaunchSessions.end(token)
        NativeLaunchSessions.end(unknownToken)
        stopKoin()
        ShadowBinder.reset()
    }

    private fun profile(scope: String = "GAME", patch: String = HostSettingsLayers.encodePatch(HostSettingsPatch()), reset: Boolean = false) = Bundle().apply {
        putString("scope", scope)
        putString("patch", patch)
        putBoolean("reset", reset)
    }

    private fun rejected(data: Bundle?, session: String? = token) {
        assertThrows(IllegalArgumentException::class.java) { provider.call("profile", session, data) }
        assertEquals("Rejected requests must not resolve the settings repository", 0, repositoryRequests.get())
    }

    private fun patchDocument() = JSONObject(HostSettingsLayers.encodePatch(HostSettingsPatch()))

    @Test fun manifestKeepsTheRendezvousPrivateAndInTheMainProcess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getProviderInfo(ComponentName(context, NativeControlProvider::class.java), 0)
        assertEquals("org.retros.console.nativecontrol", info.authority)
        assertFalse(info.exported)
        assertFalse(info.grantUriPermissions)
        assertEquals(context.applicationInfo.processName, info.processName)
    }

    @Test fun foreignUidFailsBeforeParsingOrDispatchAndCannotEndARegisteredSession() {
        val identity = NativeLaunchSessions.identity(token)
        for (uid in listOf(0, 1000, 2000, Process.myUid() + 1).filter { it != Process.myUid() }) {
            ShadowBinder.setCallingUid(uid)
            for (method in listOf("profile", "observe", "recoverFocus", "commitFocus", "reattachDisplay", "homeFocus", "end", "unsupported")) {
                val malformed = assertThrows(IllegalStateException::class.java) { provider.call(method, null, null) }
                assertEquals("Private native session boundary", malformed.message)
                val validShape = assertThrows(IllegalStateException::class.java) {
                    provider.call(method, token, if (method == "profile") profile() else Bundle())
                }
                assertEquals("Private native session boundary", validShape.message)
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(identity, NativeLaunchSessions.identity(token))
        assertEquals(0, repositoryRequests.get())
    }

    @Test fun displayReattachmentRequiresStrictShapeAndAnAlreadyLinkedLiveSession() {
        var target=-1
        val callback=object: android.os.ResultReceiver(android.os.Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int,resultData: Bundle?) {target=resultCode}
        }
        val data=Bundle().apply {
            putInt("task",527);putLong("requestedAt",android.os.SystemClock.uptimeMillis())
            putBinder("lifetime",android.os.Binder());putParcelable("result",callback)
        }
        for(invalid in listOf(Bundle(data).apply {putInt("display",12)},Bundle(data).apply {putInt("task",-1)},
            Bundle(data).apply {remove("lifetime")},Bundle(data).apply {remove("result")})) {
            assertThrows(IllegalArgumentException::class.java) {provider.call("reattachDisplay",token,invalid)}
        }
        // A registered token alone is insufficient: this Binder has never established visibility.
        provider.call("reattachDisplay",token,data)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0,target)
        assertNotNull(NativeLaunchSessions.identity(token))
        assertEquals(0,repositoryRequests.get())
    }

    @Test fun ownHomeReportsRequireAnExactShapeAndLiveWindowOwner() {
        val data=Bundle().apply {
            putBoolean("focused",true);putLong("focusedAt",0);putLong("observedAt",0)
            putLong("sequence",1);putBinder("lifetime",android.os.Binder())
        }
        for(field in data.keySet())assertThrows(IllegalArgumentException::class.java) {
            provider.call("homeFocus",null,Bundle(data).apply {remove(field)})
        }
        assertThrows(IllegalArgumentException::class.java) {provider.call("homeFocus",token,data)}
        assertThrows(IllegalArgumentException::class.java) {provider.call("homeFocus",null,Bundle(data).apply {putLong("focusedAt",1)})}
        assertThrows(IllegalArgumentException::class.java) {provider.call("homeFocus",null,Bundle(data).apply {putString("package","foreign")})}
        provider.call("homeFocus",null,data)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0,repositoryRequests.get())
    }

    @Test fun focusRecoveryRequiresAnExactPrivateRequestAndALiveObservedOwner() {
        val data=Bundle().apply {
            putInt("display",4);putInt("task",517);putLong("disconnectedAt",10000)
            putLong("lostAt",10100);putLong("reconnectedAt",30000);putLong("requestedAt",30650)
            putBinder("lifetime",android.os.Binder())
            putParcelable("result",object: android.os.ResultReceiver(android.os.Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(code: Int,result: Bundle?) {assertEquals("Unobserved owners cannot recover",0,code)}
            })
        }
        for(field in data.keySet())assertThrows(IllegalArgumentException::class.java) {
            provider.call("recoverFocus",token,Bundle(data).apply {remove(field)})
        }
        for(display in listOf(-1,0,65536))assertThrows(IllegalArgumentException::class.java) {
            provider.call("recoverFocus",token,Bundle(data).apply {putInt("display",display)})
        }
        assertThrows(IllegalArgumentException::class.java) {provider.call("recoverFocus",token,Bundle(data).apply {putInt("task",-1)})}
        assertThrows(IllegalArgumentException::class.java) {provider.call("recoverFocus",token,Bundle(data).apply {putString("package","foreign")})}
        // Registered tokens alone cannot move a task: there must also be the live observation link.
        provider.call("recoverFocus",token,data)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0,repositoryRequests.get())
    }

    @Test fun focusCommitRequiresAnExactPositiveAuthorizationAndLiveOwner() {
        val data=Bundle().apply {putLong("authorization",1);putLong("committedAt",30650);putBinder("lifetime",android.os.Binder())}
        for(field in data.keySet())assertThrows(IllegalArgumentException::class.java) {
            provider.call("commitFocus",token,Bundle(data).apply {remove(field)})
        }
        for(authorization in listOf(-1L,0L))assertThrows(IllegalArgumentException::class.java) {
            provider.call("commitFocus",token,Bundle(data).apply {putLong("authorization",authorization)})
        }
        assertThrows(IllegalArgumentException::class.java) {provider.call("commitFocus",token,Bundle(data).apply {putString("package","foreign")})}
        // Registration without a matching observed lifetime must stop before manager/task access.
        provider.call("commitFocus",token,data)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0,repositoryRequests.get())
    }

    @Test fun unregisteredAndRevokedTokensCannotReachPatchParsingOrSettings() {
        for (session in listOf(unknownToken, token)) {
            NativeLaunchSessions.end(session)
            val failure = assertThrows(IllegalArgumentException::class.java) {
                provider.call("profile", session, profile(scope = "NOT_A_LAYER", patch = "not JSON"))
            }
            assertEquals("This session is no longer registered.", failure.message)
            rejected(profile(), session)
        }
    }

    @Test fun tokenAndBundleShapeAreCheckedBeforeSettingsAccess() {
        for (session in listOf(null, "", token.dropLast(1), token + "0", "../" + token, token.replace('1', 'G'))) {
            rejected(profile(), session)
        }
        rejected(null)
        for (field in listOf("scope", "patch", "reset")) rejected(profile().apply { remove(field) })
        for (field in listOf("core", "game", "storageKey", "unexpected")) rejected(profile().apply { putString(field, "other-identity") })
        rejected(profile().apply { putString("scope", null) })
        rejected(profile().apply { putString("patch", null) })
        rejected(profile(scope = "game"))
    }

    @Test fun onlyCoreAndGameScopesCanReachTheRepository() {
        for (scope in CoreSettingsLayer.entries.filter { it != CoreSettingsLayer.CORE && it != CoreSettingsLayer.GAME }) {
            rejected(profile(scope = scope.name))
        }
        for ((index, scope) in listOf(CoreSettingsLayer.CORE, CoreSettingsLayer.GAME).withIndex()) {
            val failure = runCatching { provider.call("profile", token, profile(scope = scope.name)) }.exceptionOrNull()
            assertNotNull("A permitted scope must reach the repository trap", failure)
            assertTrue(generateSequence(failure) { it.cause }.any { it is RepositoryAccessBlocked })
            assertEquals(index + 1, repositoryRequests.get())
        }
    }

    @Test fun oversizeDeepAndMalformedPatchesNeverResolveTheRepositoryEvenForReset() {
        val utf8Oversize = patchDocument().put("values", JSONObject().put("aspect", "é".repeat(17_000))).toString()
        assertTrue(utf8Oversize.length < 32_768)
        assertTrue(utf8Oversize.toByteArray(Charsets.UTF_8).size > 32_768)
        val invalid = listOf(
            " ".repeat(32_769), utf8Oversize, "[".repeat(17) + "0" + "]".repeat(17),
            "", "[]", "{", patchDocument().toString() + " trailing",
            patchDocument().put("schemaVersion", 2).toString(),
            patchDocument().put("unknown", true).toString(),
            patchDocument().put("values", JSONObject().put("autosave", true)).toString(),
            patchDocument().put("values", JSONObject().put("unknown", "true")).toString()
        )
        for (patch in invalid) for (reset in listOf(false, true)) rejected(profile(patch = patch, reset = reset))
    }

    @Test fun outOfRangeOptionsAndReservedOrDuplicateMappingsCannotReachSettings() {
        val invalid = listOf(
            patchDocument().put("values", JSONObject().put("deadZone", "0.96")).toString(),
            patchDocument().put("values", JSONObject().put("audioLatencyMs", "251")).toString(),
            patchDocument().put("values", JSONObject().put("audioVolume", "NaN")).toString(),
            patchDocument().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", KeyEvent.KEYCODE_HOME).put("button", 0))).toString(),
            patchDocument().put("inputMapping", JSONArray().put(JSONObject().put("keyCode", KeyEvent.KEYCODE_BUTTON_A).put("button", 16))).toString(),
            patchDocument().put("inputMapping", JSONArray()
                .put(JSONObject().put("keyCode", KeyEvent.KEYCODE_BUTTON_A).put("button", 0))
                .put(JSONObject().put("keyCode", KeyEvent.KEYCODE_BUTTON_A).put("button", 8))).toString()
        )
        for (patch in invalid) rejected(profile(patch = patch))
    }

    @Test fun unsupportedOperationsCannotBecomeAnAlternateSettingsWritePath() {
        assertThrows(IllegalArgumentException::class.java) { provider.call("update", token, profile()) }
        val uri = Uri.parse("content://org.retros.console.nativecontrol")
        assertThrows(UnsupportedOperationException::class.java) { provider.query(uri, null, null, null, null) }
        assertThrows(UnsupportedOperationException::class.java) { provider.insert(uri, null) }
        assertThrows(UnsupportedOperationException::class.java) { provider.update(uri, null, null, null) }
        assertThrows(UnsupportedOperationException::class.java) { provider.delete(uri, null, null) }
        assertNull(provider.getType(uri))
        assertEquals(0, repositoryRequests.get())
    }

    @Test fun debugHarnessRequiresDumpAndHasNoMainOrReleaseDeclarationOrSource() {
        val name = "org.retros.console.emulation.runtime.NativeTestActivity"
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (BuildConfig.DEBUG) {
            val info = context.packageManager.getActivityInfo(ComponentName(context, name), 0)
            assertTrue(info.exported)
            assertEquals(Manifest.permission.DUMP, info.permission)
            assertTrue(info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        } else {
            assertThrows(PackageManager.NameNotFoundException::class.java) {
                context.packageManager.getActivityInfo(ComponentName(context, name), 0)
            }
        }

        // Also guard the source-set boundary when this suite runs against the debug manifest.
        val working = File(requireNotNull(System.getProperty("user.dir")))
        val sources = listOf(File(working, "src"), File(working, "app/src"))
            .first { File(it, "main/AndroidManifest.xml").isFile }
        for (variant in listOf("main", "release")) {
            val directory = File(sources, variant)
            assertFalse(directory.walkTopDown().any { it.isFile && it.name in setOf("NativeTestActivity.kt", "NativeTestActivity.java") })
            val manifest = File(directory, "AndroidManifest.xml")
            if (manifest.isFile) {
                val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
                val activities = parser.parse(manifest).getElementsByTagName("activity")
                for (index in 0 until activities.length) {
                    val activity = activities.item(index) as org.w3c.dom.Element
                    assertFalse(activity.getAttributeNS("http://schemas.android.com/apk/res/android", "name").endsWith("NativeTestActivity"))
                }
            }
        }
    }
}
