package org.retros.console

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.LaunchContracts
import org.retros.console.emulator.ProviderCatalog
import org.retros.console.model.Game
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Documents-provider URI contracts; no broad-storage access or actual emulator is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], manifest=Config.NONE, application=android.app.Application::class)
class HomeDocumentPathTest {
    private val authority="com.android.externalstorage.documents"
    private fun document(id: String)=DocumentsContract.buildDocumentUri(authority, id)

    @Test fun documentsHomeAliasMapsToPrimaryDocumentsAndPreservesNames() {
        val tree=DocumentsContract.buildTreeDocumentUri(authority, "home:RetrOSTransfers")
        val child=DocumentsContract.buildDocumentUriUsingTree(tree, "home:RetrOSTransfers/日本語/Track 01.bin")
        assertEquals("/storage/emulated/0/Documents/RetrOSTransfers/日本語/Track 01.bin", LaunchContracts.externalPath(child))
        assertEquals(LaunchContracts.externalPath(document("primary:Documents/RetrOSTransfers/game.sfc")),
            LaunchContracts.externalPath(document("home:RetrOSTransfers/game.sfc")))
    }

    @Test fun retroarchHomeDocumentUsesTheCurrentUsersExternalStorage() {
        val provider=ProviderCatalog.all.first {it.id=="retroarch64"}
        val uri=document("home:RetrOSTransfers/Game One.sfc")
        val intent=LaunchContracts.intent(provider, Game("fixture", "Game One", "snes", uri=uri.toString()), emptyMap())
        assertEquals(Environment.getExternalStorageDirectory().absolutePath+"/Documents/RetrOSTransfers/Game One.sfc", intent.getStringExtra("ROM"))
        assertEquals(uri, intent.clipData!!.getItemAt(0).uri)
    }

    @Test fun homeAliasCannotEscapeDocumentsThroughDotSegmentsOrBackslashes() {
        listOf("../secret.sfc", "set/../../secret.sfc", "./game.sfc", "set/../game.sfc", "set\\..\\secret.sfc").forEach { relative ->
            assertNull("Unsafe home document was mapped: $relative", LaunchContracts.externalPath(document("home:$relative")))
        }
        // The URI escape sequence becomes '..' when DocumentsContract extracts the document ID.
        assertNull(LaunchContracts.externalPath(Uri.parse("content://$authority/document/home%3A%2E%2E%2Fsecret.sfc")))
    }

    @Test fun treesUnknownProvidersAndEmptyHomeDocumentsAreNotGamePaths() {
        assertNull(LaunchContracts.externalPath(DocumentsContract.buildTreeDocumentUri(authority, "home:RetrOSTransfers")))
        assertNull(LaunchContracts.externalPath(document("home:")))
        assertNull(LaunchContracts.externalPath(DocumentsContract.buildDocumentUri("untrusted.documents", "home:game.sfc")))
        assertNull(LaunchContracts.externalPath(Uri.parse("file:///storage/emulated/0/Documents/game.sfc")))
        assertNull(LaunchContracts.externalPath(document("other:game.sfc")))
    }
}
