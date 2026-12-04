package org.retros.console.startup

import android.content.Intent
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.retros.console.*
import org.retros.console.data.LibraryRepository
import org.retros.console.data.SettingsRepository
import org.retros.console.theme.ThemeSpec
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=RetrosApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class StartupRetryTest {
    @Test fun retryReplacesExistingStalledViewModelAndKeepsLibrary() {
        androidx.test.core.app.ApplicationProvider.getApplicationContext<RetrosApplication>()
        val repository=GlobalContext.get().get<LibraryRepository>()
        runBlocking {repository.demo(true);GlobalContext.get().get<SettingsRepository>().theme(ThemeSpec(reducedMotion=true))}
        fun await(predicate: ()->Boolean) {
            val deadline=System.nanoTime()+15_000_000_000L
            while(!predicate() && System.nanoTime()<deadline){shadowOf(Looper.getMainLooper()).idle();Thread.sleep(20)}
            assertTrue(predicate())
        }
        try {
            Robolectric.buildActivity(MainActivity::class.java).setup().use {controller ->
                val old=ViewModelProvider(controller.get())[AppViewModel::class.java]
                await {old.ready.value}
                val games=old.games.value
                val settings=old.settings.value
                old.ready.value=false
                controller.newIntent(Intent(controller.get(),MainActivity::class.java).putExtra("retros.retry_startup",true))
                await {ViewModelProvider(controller.get())[AppViewModel::class.java].let {it!==old && it.ready.value}}
                val fresh=ViewModelProvider(controller.get())[AppViewModel::class.java]
                assertEquals(games,fresh.games.value)
                assertEquals(settings,fresh.settings.value)
            }
        } finally {stopKoin()}
    }
}
