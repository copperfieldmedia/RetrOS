package org.retros.console.display

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder

/** One authenticated helper reference. A superseded helper's death cannot clear its replacement. */
internal object DisplayBridgeConnection {
    private class Connection(val binder: IBinder) {
        val death=IBinder.DeathRecipient {disconnect(this)}
    }
    private val lock=Any()
    @Volatile private var current: Connection?=null
    val binder: IBinder? get()=current?.binder?.takeIf {it.isBinderAlive}

    fun connect(binder: IBinder): Boolean=synchronized(lock) {
        if(current?.binder===binder && binder.isBinderAlive)return@synchronized true
        if(!binder.isBinderAlive)return@synchronized false
        val next=Connection(binder)
        try {binder.linkToDeath(next.death,0)}catch(_: Exception){return@synchronized false}
        // Death may race registration; never publish an already dead connection.
        if(!binder.isBinderAlive){runCatching {binder.unlinkToDeath(next.death,0)};return@synchronized false}
        val previous=current
        current=next
        previous?.let {runCatching {it.binder.unlinkToDeath(it.death,0)}}
        true
    }
    private fun disconnect(connection: Connection)=synchronized(lock) {
        if(current===connection)current=null
    }
    internal fun clear()=synchronized(lock) {
        val previous=current;current=null
        previous?.let {runCatching {it.binder.unlinkToDeath(it.death,0)}}
        Unit
    }
}

/** Rendezvous only: DUMP permission plus explicit root/shell UID, with no stored or queried data. */
class DisplayBridgeProvider: ContentProvider() {
    companion object {const val AUTHORITY="org.retros.console.displaybridge"}
    override fun onCreate()=true
    private fun enforceShell() {
        if(Binder.getCallingUid() !in setOf(0,2000))throw SecurityException("ADB shell required")
    }
    override fun call(method: String,arg: String?,extras: Bundle?): Bundle {
        // Authenticate before examining method arguments or unparcelling their contents.
        enforceShell()
        require(method=="connect" && arg==null) {"Unsupported display bridge method"}
        require(extras!=null && extras.keySet()==setOf("bridge")) {"Expected display bridge Binder"}
        val bridge=requireNotNull(extras.getBinder("bridge")) {"Expected display bridge Binder"}
        check(DisplayBridgeConnection.connect(bridge)) {"Display bridge is unavailable"}
        return Bundle().apply {putBoolean("connected",true)}
    }
    private fun unsupported(): Nothing {enforceShell();throw UnsupportedOperationException("Display bridge rendezvous only")}
    override fun query(uri: Uri,projection: Array<out String>?,selection: String?,selectionArgs: Array<out String>?,sortOrder: String?): Cursor?=unsupported()
    override fun getType(uri: Uri): String?=unsupported()
    override fun insert(uri: Uri,values: ContentValues?): Uri?=unsupported()
    override fun delete(uri: Uri,selection: String?,selectionArgs: Array<out String>?): Int=unsupported()
    override fun update(uri: Uri,values: ContentValues?,selection: String?,selectionArgs: Array<out String>?): Int=unsupported()
}
