package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class PspAssetsTest {
    @Test fun pspSystemDialogsHaveBothAtlasPartsAndOldInstallationsAreUpgraded() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val root=PspAssets.prepare(context)
        val meta=File(root,"PPSSPP/ppge_atlas.meta")
        assertTrue(meta.length()>1000)
        assertTrue(File(root,"PPSSPP/ppge_atlas.zim").length()>1000)
        val ready=File(root,".complete");val revision=ready.readText()
        assertTrue(revision.contains(':'))
        assertTrue(meta.delete());ready.writeText(revision.substringBefore(':'))
        assertEquals(root,PspAssets.prepare(context))
        assertTrue(meta.length()>1000);assertEquals(revision,ready.readText())
    }
}
