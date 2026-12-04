package org.retros.console

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.LibraryRepository
import org.retros.console.data.SettingsRepository
import java.io.File

/** User handed remaining artwork back to manual scraping. No provider/network
 * calls: clear only broken references in the fixed audited recovery set, and
 * restore the temporary phone-only output preference to Automatic. */
@RunWith(AndroidJUnit4::class)
class FinishRecoveryHandoffTest {
    @Test fun leaveMissingArtworkReadyForManualScraping(): Unit=runBlocking {
        val instrument=InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("retros.finishArtworkHandoff")=="true")
        val expected=InstrumentationRegistry.getArguments().getString("retros.expectedMissing")?.toIntOrNull()
        require(expected!=null && expected in 0..376)
        val context=instrument.targetContext
        val ids=JSONArray(File(context.filesDir,"artwork-recovery-targets.json").readText()).let {a->List(a.length()){a.getString(it)}.toSet()}
        assertEquals("Audited target set",376,ids.size)
        val library=GlobalContext.get().get<LibraryRepository>();library.refresh()
        val before=library.games.value.associateBy {it.id}
        val directory=File(context.filesDir,"artwork").canonicalFile
        val missing=before.values.filter {it.id in ids && it.artwork.isNotBlank() && File(it.artwork).canonicalFile.parentFile==directory && (!File(it.artwork).isFile || File(it.artwork).length()==0L)}
        assertEquals("Audited missing references",expected,missing.size)
        for(game in missing)library.update(game.id) {current ->
            if(current.artwork==game.artwork && (!File(current.artwork).isFile || File(current.artwork).length()==0L))current.copy(artwork="",artworkCredit="") else current
        }
        library.refresh()
        val after=library.games.value.associateBy {it.id}
        assertEquals("Library identity retained",before.keys,after.keys)
        assertTrue("Non-artwork metadata retained",before.mapValues {it.value.copy(artwork="",artworkCredit="")}==after.mapValues {it.value.copy(artwork="",artworkCredit="")})
        val cleared=missing.map {it.id}.toSet()
        assertTrue("All missing references available to normal scraping",cleared.all {after.getValue(it).artwork.isBlank() && after.getValue(it).artworkCredit.isBlank()})
        assertTrue("All other entries unchanged",before.filterKeys {it !in cleared}==after.filterKeys {it !in cleared})
        val settings=GlobalContext.get().get<SettingsRepository>()
        val original=settings.settings.first()
        settings.option("display_output","auto")
        val restored=settings.settings.first()
        assertEquals("Automatic display output restored","auto",restored.values["display_output"])
        assertTrue("Other settings retained",original.copy(values=original.values-"display_output")==restored.copy(values=restored.values-"display_output"))
        instrument.sendStatus(0,Bundle().apply {putString("stream","\nManual artwork handoff: ${cleared.size} broken references cleared; existing covers and non-artwork metadata retained. Automatic output restored. No provider calls.\n")})
    }
}
