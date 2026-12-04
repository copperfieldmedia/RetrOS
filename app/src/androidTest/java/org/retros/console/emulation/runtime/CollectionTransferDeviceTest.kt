package org.retros.console.emulation.runtime

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.retros.console.data.LibraryRepository
import org.retros.console.library.GameMedia

/** Read-only library evidence for opt-in backup transfers between two physical devices. */
@RunWith(AndroidJUnit4::class)
class CollectionTransferDeviceTest {
    @Test fun inventory() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("retros.portableBackup.inventory") == "true")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = GlobalContext.get().get<LibraryRepository>()
        repo.refresh()
        val saves = File(ctx.filesDir, "native-saves")
        val entries = JSONArray()
        val covers = mutableMapOf<File,String>()
        val sampledKinds = mutableSetOf<String>()

        fun sha(input: InputStream) = input.use { stream ->
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }

        for (game in repo.games.value.filter { !it.demo && !it.missing }) {
            val row = JSONObject().put("id",game.id).put("system",game.systemId)
                .put("title", game.title).put("path", game.relativePath).put("rom", game.sha256)
            val image = File(game.artwork)
            if (image.isFile) row.put("cover", covers.getOrPut(image) { sha(image.inputStream()) })
            val media = JSONArray()
            for (file in GameMedia.decode(game.media)) {
                val item = JSONObject().put("name",file.name).put("kind",file.kind)
                if (file.kind !in sampledKinds) {
                    runCatching { ctx.contentResolver.openInputStream(Uri.parse(file.uri))?.let(::sha) }
                        .getOrNull()?.let { item.put("sha",it); sampledKinds.add(file.kind) }
                }
                media.put(item)
            }
            if (media.length() > 0) row.put("media",media)
            val states = JSONArray()
            for (state in StateGallery.list(saves,game.id)) {
                val storage = SessionStorage(saves,game.id,state.coreId,state.version,state.abi,state.commit,state.contentHash)
                val item = JSONObject().put("core",state.coreId).put("version",state.version).put("commit",state.commit)
                    .put("abi",state.abi).put("content",state.contentHash).put("slot",state.slot)
                    .put("title",state.title).put("savedAt",state.savedAt)
                val saved = runCatching { storage.read("state",state.slot) }.getOrNull()
                if (saved == null) item.put("unreadable",true) else item.put("sha",digest(saved.bytes))
                state.preview?.let { picture ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(picture.path,bounds)
                    item.put("preview",sha(picture.inputStream()))
                    item.put("width",bounds.outWidth).put("height",bounds.outHeight)
                }
                states.put(item)
            }
            if (states.length() > 0) row.put("states",states)
            entries.put(row)
        }
        val target = File(requireNotNull(ctx.externalCacheDir),"retros-transfer-inventory.json")
        SessionStorage.atomic(target,entries.toString().toByteArray(Charsets.UTF_8))
        Log.i("RetrOSBackupCheck","Checked ${entries.length()} library games")
        Unit
    }
}
