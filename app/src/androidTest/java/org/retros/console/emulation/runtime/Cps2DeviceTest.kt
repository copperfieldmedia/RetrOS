package org.retros.console.emulation.runtime

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext
import org.retros.console.data.LibraryRepository
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.execution.preferredProviderId
import org.retros.console.model.Game
import java.io.File

/** Opt-in test against an existing document in a user-granted ROM tree. Uses isolated saves. */
@RunWith(AndroidJUnit4::class)
class Cps2DeviceTest {
    @Test fun playOwnedBoardAndRestoreAfterReopening() {
        val args = InstrumentationRegistry.getArguments()
        val document = args.getString("cps2Document").orEmpty()
        assumeTrue("Supply an existing CPS-2 document ID", document.isNotEmpty())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val grant = context.contentResolver.persistedUriPermissions.first { permission ->
            permission.isReadPermission && permission.uri.authority == "com.android.externalstorage.documents" &&
                document.startsWith(DocumentsContract.getTreeDocumentId(permission.uri).trimEnd('/') + "/")
        }
        val uri = DocumentsContract.buildDocumentUriUsingTree(grant.uri, document)
        val extension = document.substringAfterLast('.').lowercase()
        assertTrue(Cps2Content.detect(context, uri, extension))
        val game = if (args.getString("cps2Library") == "true") {
            val library = GlobalContext.get().get<LibraryRepository>()
            runBlocking { library.refresh() }
            library.games.value.single { it.uri == uri.toString() && it.dingooCps2 && !it.missing }
        } else Game("device-check", document.substringAfterLast('/'), "arcade", uri=uri.toString(),
            relativePath=document, root=grant.uri.toString(), contentFormat="cp2")
        val compatible = NativeRuntime.providers(context).filter { it.supports(game) }.map { it.availability(context, game) }
        assertEquals("native:cps2", preferredProviderId(game, compatible))
        assertTrue(compatible.single { it.provider.id == "native:cps2" }.ready)
        val core = NativeRuntime.manifest(context).cores.single { it.id == "cps2" }
        val staged = NativeContent.stage(context, uri, game.id, extension, core.contentExtensions, arcade=true)
        val temp = kotlin.io.path.createTempDirectory(context.cacheDir.toPath(), "cps2-device-").toFile()
        try {
            val sys = File(temp, "system").apply { mkdir() }
            val saves = SessionStorage(temp, game.id, core.id, core.version, contentHash=staged.sha256).directory
            val audio = ShortArray(16384)
            var heard = false
            val frames = mutableSetOf<Int>()
            fun open() = NativeCore.create("libretros_cps2.so", sys.path, saves.path).also {
                NativeCore.load(it, staged.path, byteArrayOf())
            }
            var handle = open()
            try {
                fun run(count: Int, buttons: Int = 0) {
                    NativeCore.buttons(handle, buttons)
                    repeat(count) { i ->
                        val samples = NativeCore.frame(handle, audio)
                        if (!heard) heard = (0 until samples).any { audio[it].toInt() != 0 }
                        if (i % 90 == 0) frames += NativeCore.preview(handle).contentHashCode()
                    }
                }
                // Boards finish their startup checks at different times; insert a coin, start,
                // and choose a character across several input windows before checking gameplay.
                repeat(8) {
                    run(114)
                    run(5, 1 shl 2)
                    run(8)
                    run(5, 1 shl 3)
                    run(10)
                    run(7, 1 shl 0)
                    run(14)
                }
                val state = NativeCore.saveState(handle)
                assertTrue(state.size > 1024)
                run(90, 1 shl 7)
                NativeCore.loadState(handle, state)
                run(1)
                val expected = NativeCore.preview(handle)
                assertTrue("No gameplay image", expected.size > 100)
                run(8)
                val continued = NativeCore.preview(handle)
                NativeCore.close(handle)
                handle = 0
                handle = open()
                NativeCore.loadState(handle, state)
                run(1)
                assertArrayEquals("Cold state opened on a different frame", expected, NativeCore.preview(handle))
                run(8)
                assertArrayEquals("Game diverged after resuming", continued, NativeCore.preview(handle))
                assertTrue("No changing frames", frames.size >= 3)
                assertTrue("No non-silent stereo audio", heard)
                android.util.Log.i("RetrOSCps2Test", "${File(staged.path).name} · ${frames.size} distinct previews · ${state.size} state bytes · stereo audio")
            } finally { if (handle != 0L) NativeCore.close(handle) }
        } finally { staged.cleanup(); temp.deleteRecursively() }
    }
}
