package org.retros.console

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.data.SettingsRepository
import org.retros.console.model.LibraryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=Application::class)
class RomFolderSettingsTest {
    @Test fun refreshPreservesFolderOverrideAndSeparateReceivingDestinationAcrossRegrant()=runBlocking {
        val settings=SettingsRepository(ApplicationProvider.getApplicationContext())
        val folder=LibraryFolder("content://library/old","My collection")
        settings.romLibrary(folder,true)
        settings.folders(listOf(folder.copy(systemId="ps2")))
        settings.option("transfer_folder","content://separate/receiver")
        settings.regrantFolder(folder.uri,"content://library/new")
        settings.romLibrary(folder.copy(uri="content://library/new",name="Different label"),false)
        val refreshed=settings.settings.first()
        assertEquals(listOf(folder.copy(uri="content://library/new",systemId="ps2")),refreshed.folders)
        assertEquals("content://library/new",refreshed.values["rom_library"])
        assertEquals("content://separate/receiver",refreshed.values["transfer_folder"])
        // An explicit receiving-folder selection may still choose the managed root.
        settings.romLibrary(folder.copy(uri="content://library/new"),true)
        val selected=settings.settings.first()
        assertEquals("content://library/new",selected.values["transfer_folder"])
        assertEquals("ps2",selected.folders.single().systemId)
    }
}
