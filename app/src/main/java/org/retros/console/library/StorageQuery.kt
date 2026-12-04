package org.retros.console.library

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resumeWithException

/** Bounds both the wait and workers used by a document provider that stops responding. */
internal object StorageQuery {
    private val workers=java.util.concurrent.ThreadPoolExecutor(0,2,60,java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue<Runnable>(),java.util.concurrent.ThreadFactory {work->Thread(work,"RetrOS storage").apply {isDaemon=true}})
    suspend fun read(context: Context,uri: Uri,columns: Array<String>): Cursor?=withTimeoutOrNull(30_000) {
        suspendCancellableCoroutine {continuation ->
            val signal=CancellationSignal()
            val future=try {workers.submit {
                try {
                    val cursor=context.contentResolver.query(uri,columns,null,null,null,signal)
                    continuation.resume(cursor) {_,late,_ -> late?.close()}
                } catch(error: Exception) {if(continuation.isActive)continuation.resumeWithException(error)}
            }} catch(error: Exception) {continuation.resumeWithException(error);return@suspendCancellableCoroutine}
            continuation.invokeOnCancellation {signal.cancel();future.cancel(true)}
        }
    }
}
