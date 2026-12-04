package org.retros.console.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import kotlinx.coroutines.ensureActive

/** Recover only named incomplete files created by this importer, never arbitrary hidden files. */
internal class ImportPartials(private val context: Context) {
    private val prefs=context.getSharedPreferences("rom_import_partials",Context.MODE_PRIVATE)
    @Synchronized fun remember(file: DocumentFile) {
        val name=requireNotNull(file.name);require(name.startsWith(".retros-part-"))
        val entries=JSONObject(prefs.getString("files","{}")!!);entries.put(file.uri.toString(),name)
        check(prefs.edit().putString("files",entries.toString()).commit()) {"Could not record the pending import."}
    }
    @Synchronized fun forget(uri: Uri) {
        val entries=JSONObject(prefs.getString("files","{}")!!);entries.remove(uri.toString())
        prefs.edit().putString("files",entries.toString()).commit()
    }
    suspend fun recover() {
        val entries=JSONObject(prefs.getString("files","{}")!!)
        for(value in entries.keys()) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            try {
                val uri=Uri.parse(value);require(uri.scheme=="content")
                StorageQuery.read(context,uri,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME))?.use {cursor ->
                    if(!cursor.moveToFirst() || cursor.getString(0)!=entries.getString(value))forget(uri)
                    else if(DocumentsContract.deleteDocument(context.contentResolver,uri))forget(uri)
                }
            }catch(cancelled: kotlinx.coroutines.CancellationException){throw cancelled}
            catch(_: Exception) { /* Keep inaccessible records for the next granted connection. */ }
        }
    }
}
