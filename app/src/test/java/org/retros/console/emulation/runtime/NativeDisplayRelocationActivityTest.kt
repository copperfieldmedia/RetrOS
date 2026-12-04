package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.model.Game
import org.retros.console.theme.ThemeSpec
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeDisplayRelocationActivityTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    private val token="11111111-1111-1111-1111-111111111111"

    @Test fun tokenOnlyFreshActivityCannotStartOrEndTheExistingSession() {
        NativeLaunchSessions.register(token,"sameboy","existing-game")
        val identity=NativeLaunchSessions.identity(token)
        val intent=NativeDisplayRelocation.intent(context,token)
        assertEquals(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP,intent.flags)
        assertFalse(intent.hasExtra("native_session"))
        val controller=Robolectric.buildActivity(NativeGameActivity::class.java,intent).create()
        try {
            assertTrue(controller.get().isFinishing)
            assertSame(identity,NativeLaunchSessions.identity(token))
            assertNull(ViewModelProvider(controller.get())[NativeSessionOwner::class.java].session)
        }finally {controller.destroy();NativeLaunchSessions.end(token)}
    }

    @Test fun relocationDeliveryAndRecreationRetainOriginalIntentOwnerSessionAndPause()=runBlocking {
        val core=NativeRuntime.manifest(context).cores.first {it.id=="sameboy"}
        // Unavailable content is deliberate: exercise Activity ownership without loading JNI
        // or pretending this Robolectric lifecycle check is a real-core gameplay test.
        val original=NativeRuntime.sessionIntent(context,core,
            Game("relocation-fixture","Fixture","gb","content://org.retros.tests/missing.gb",relativePath="missing.gb"),ThemeSpec(),emptyMap())
        val originalPayload=original.getStringExtra("native_session")
        val currentToken=JSONObject(originalPayload!!).getString("token")
        val controller=Robolectric.buildActivity(NativeGameActivity::class.java,original).setup()
        try {
            val activity=controller.get()
            val owner=ViewModelProvider(activity)[NativeSessionOwner::class.java]
            val session=requireNotNull(owner.session)
            withTimeout(5000){session.status.first {it.closed}}
            controller.newIntent(NativeDisplayRelocation.intent(context,currentToken))
            assertEquals(originalPayload,activity.intent.getStringExtra("native_session"))
            assertTrue(owner.menuOpened)
            assertSame(session,owner.session)
            controller.recreate()
            val replacement=controller.get()
            val retained=ViewModelProvider(replacement)[NativeSessionOwner::class.java]
            assertNotSame(activity,replacement)
            assertSame(owner,retained)
            assertSame(session,retained.session)
            assertSame(owner.lifetime,retained.lifetime)
            assertTrue(retained.menuOpened)
            assertEquals(originalPayload,replacement.intent.getStringExtra("native_session"))
        }finally {controller.pause().stop().destroy()}
    }

    @Test fun relocationMatcherRejectsOtherTokensOrAdditionalLaunchData() {
        assertTrue(NativeDisplayRelocation.matches(NativeDisplayRelocation.intent(context,token),token))
        assertFalse(NativeDisplayRelocation.matches(NativeDisplayRelocation.intent(context,"other"),token))
        assertFalse(NativeDisplayRelocation.matches(NativeDisplayRelocation.intent(context,token).putExtra("native_session","{}"),token))
    }
}
