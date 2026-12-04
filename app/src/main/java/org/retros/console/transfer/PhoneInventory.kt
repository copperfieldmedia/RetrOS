package org.retros.console.transfer

import android.content.Context
import android.net.Uri
import android.database.Cursor
import android.os.CancellationSignal
import android.provider.DocumentsContract
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resumeWithException
import org.retros.console.library.RomFolders
import java.util.Base64
import java.util.Locale
import java.util.UUID

data class PhoneFile(val path: String,val size: Long)
data class PhoneSnapshot(val id: String,val created: Long,val files: List<PhoneFile>)

/** Metadata only, restricted to the receiver's existing storage grant. No file contents leave Android. */
class PhoneInventory(private val context: Context) {
    companion object {
        // A provider that ignores cancellation cannot consume an unbounded number of workers.
        private val queries=java.util.concurrent.ThreadPoolExecutor(0,2,60,java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.SynchronousQueue<Runnable>(),java.util.concurrent.ThreadFactory {work->Thread(work,"RetrOS inventory").apply {isDaemon=true}})
    }
    private suspend fun query(uri: Uri,columns: Array<String>): Cursor?=suspendCancellableCoroutine { continuation ->
        val signal=CancellationSignal()
        val future=try {queries.submit {
            try {
                val cursor=context.contentResolver.query(uri,columns,null,null,null,signal)
                continuation.resume(cursor) {_,late,_ -> late?.close()}
            } catch(error: Exception) {if(continuation.isActive)continuation.resumeWithException(error)}
        }} catch(error: Exception) {continuation.resumeWithException(error);return@suspendCancellableCoroutine}
        continuation.invokeOnCancellation {signal.cancel();future.cancel(true)}
    }
    suspend fun read(root: Uri,limit: Int=50_000): PhoneSnapshot=withTimeout(60_000) {
        val directory=RomFolders.open(context,root)
        val rootId=DocumentsContract.getDocumentId(directory.uri)
        val visited=mutableSetOf<String>()
        val names=mutableSetOf<String>()
        val files=mutableListOf<PhoneFile>()
        var rows=0
        suspend fun walk(id: String,prefix: String,depth: Int) {
            currentCoroutineContext().ensureActive()
            check(depth<12 && visited.size<10_000 && visited.add(id)) { "Folder exceeds inventory limits" }
            val children=DocumentsContract.buildChildDocumentsUriUsingTree(directory.uri,id)
            val columns=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE)
            val directories=mutableListOf<Pair<String,String>>()
            query(children,columns)?.use { cursor ->
                while(cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    check(++rows<=100_000) { "Folder exceeds inventory limits" }
                    val child=cursor.getString(0) ?: error("Missing document ID")
                    val name=cursor.getString(1) ?: error("Missing filename")
                    // ExternalStorageProvider IDs must remain directly below the requested parent.
                    val parent=if(id.endsWith(':'))id else "$id/"
                    check(child.startsWith(parent) && child.removePrefix(parent)==name) { "Storage returned an outside document" }
                    if(name.startsWith('.'))continue
                    val path=prefix+name
                    TransferProtocol.path(Base64.getUrlEncoder().withoutPadding().encodeToString(path.toByteArray()))
                    check(names.add(path.lowercase(Locale.ROOT))) { "Ambiguous file names" }
                    val mime=cursor.getString(2) ?: error("Unknown file type")
                    if(mime==DocumentsContract.Document.MIME_TYPE_DIR) {
                        if(name.lowercase(Locale.ROOT) !in setOf("saves","savestates","artwork","covers","screenshots","thumbnails"))directories.add(child to "$path/")
                    } else if(TransferProtocol.allowed(path.split('/'))) {
                        check(!cursor.isNull(3) && cursor.getLong(3)>=0 && files.size<limit) { "File metadata unavailable or library too large" }
                        files.add(PhoneFile(path,cursor.getLong(3)))
                    }
                }
            } ?: error("Cannot read storage")
            for((child,path) in directories)walk(child,path,depth+1)
        }
        walk(rootId,"",0)
        PhoneSnapshot(UUID.randomUUID().toString(),System.currentTimeMillis(),files.sortedBy {it.path.lowercase(Locale.ROOT)})
    }
}
