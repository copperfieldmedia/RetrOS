package org.retros.console.emulation.runtime

import android.os.Bundle
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.SettingsRepository
import org.retros.console.emulation.catalog.CoreSettingsLayer
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NativeCoreDefaultsDeviceTest {
    @Test fun pauseResetRemovesOnlyTheTestGameProfile()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val repository=GlobalContext.get().get<SettingsRepository>()
        val core=NativeRuntime.manifest(context).cores.single {it.id=="play"}
        val game=UUID.randomUUID().toString()
        val token=UUID.randomUUID().toString()
        val key=NativeRuntime.profileKey(core.id,CoreSettingsLayer.GAME,game)
        val uri=Uri.parse("content://org.retros.console.nativecontrol")
        val before=repository.settings.first().values
        val expected=NativeRuntime.launchOptions(core,"ps2",game,before)
        NativeLaunchSessions.register(token,core.id,game,"ps2")
        try {
            val pin=Bundle().apply {putString("version",core.version);putString("commit",core.commit)}
            val edit=Bundle(pin).apply {putString("key","play_res_multi");putString("value","2x")}
            context.contentResolver.call(uri,"coreProfile",token,edit)
            assertTrue(key in repository.settings.first().values)
            val reply=context.contentResolver.call(uri,"resetCoreProfile",token,pin)
            val effective=JSONObject(requireNotNull(reply?.getString("options")))
            assertEquals(expected,effective.keys().asSequence().associateWith {effective.getString(it)})
            val after=repository.settings.first().values
            assertFalse(key in after)
            assertEquals(before.filterKeys {it.startsWith("native.profile.")},after.filterKeys {it.startsWith("native.profile.")})
        } finally {NativeLaunchSessions.end(token);repository.clearOption(key)}
    }
}
