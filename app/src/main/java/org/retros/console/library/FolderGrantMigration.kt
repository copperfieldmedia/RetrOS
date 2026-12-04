package org.retros.console.library

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Journal is durable before either store changes. Every step is idempotent. */
class FolderGrantMigration(
    private val read: suspend ()->Pair<String,String>?,
    private val write: suspend (Pair<String,String>?)->Unit,
    private val rows: suspend (String,String)->Unit,
    private val settings: suspend (String,String)->Unit
) {
    // Old view models may finish NonCancellable work while a new one starts.
    // One process-wide lock protects the one durable application journal.
    companion object {private val mutex=Mutex()}
    suspend fun recover()=mutex.withLock {read()?.let {finish(it)}}
    suspend fun change(old: String,new: String)=mutex.withLock {
        read()?.let {finish(it)}
        val move=old to new
        write(move)
        finish(move)
    }
    private suspend fun finish(move: Pair<String,String>)=withContext(NonCancellable) {
        rows(move.first,move.second)
        settings(move.first,move.second)
        write(null)
    }
}
