package org.retros.console.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.util.Locale

/** Keeps descendant document URIs inside their original persisted tree grant. */
object RomFolders {
    fun documentId(uri: Uri)=runCatching {DocumentsContract.getDocumentId(uri)}.getOrElse {DocumentsContract.getTreeDocumentId(uri)}
    fun sameLocation(a: Uri,b: Uri)=a.authority==b.authority && documentId(a)==documentId(b)
    fun overlaps(a: Uri,b: Uri): Boolean {
        if(a.authority!=b.authority)return false
        val x=documentId(a);val y=documentId(b)
        fun inside(child: String,parent: String)=child==parent || child.startsWith(if(parent.endsWith(':'))parent else "$parent/")
        return inside(x,y) || inside(y,x)
    }
    fun child(context: Context,parent: DocumentFile,name: String,systemAlias: Boolean=false): DocumentFile? {
        val system=if(systemAlias)SystemFolders.system(name) else null
        val matches=mutableListOf<String>()
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(parent.uri,DocumentsContract.getDocumentId(parent.uri))
        context.contentResolver.query(children,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use {cursor ->
            val column=cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            var count=0
            while(cursor.moveToNext()) {
                check(++count<=100000) {"Folder contains too many entries."}
                val entry=cursor.getString(column) ?: error("Storage returned an unnamed entry")
                if(RomFolderCatalog.sameName(entry,name) || (system!=null && SystemFolders.system(entry)==system))matches.add(entry)
            }
        } ?: error("Cannot read destination folder. Re-grant storage access.")
        // Regional/alternate folders may coexist. An explicitly named destination
        // wins; only fall back to an alias when there is exactly one candidate.
        val exact=matches.filter {RomFolderCatalog.sameName(it,name)}
        val candidates=exact.ifEmpty {matches}
        require(candidates.size<=1) {"Multiple folders match $name. Choose an exact destination folder."}
        return candidates.singleOrNull()?.let {parent.findFile(it) ?: error("Destination changed while reading. Try again.")}
    }
    fun grant(uri: Uri)=DocumentsContract.buildTreeDocumentUri(uri.authority,DocumentsContract.getTreeDocumentId(uri))
    fun retainWriteAccess(context: Context,uri: Uri) {
        context.contentResolver.takePersistableUriPermission(grant(uri),Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
    fun open(context: Context,uri: Uri): DocumentFile {
        val root=DocumentFile.fromTreeUri(context,uri) ?: error("Folder unavailable")
        val tree=DocumentsContract.getTreeDocumentId(uri)
        val target=runCatching {DocumentsContract.getDocumentId(uri)}.getOrDefault(tree)
        if(target==tree)return root
        require(uri.authority=="com.android.externalstorage.documents") {"Choose a local storage folder."}
        val prefix=if(tree.endsWith(':'))tree else "$tree/"
        require(target.startsWith(prefix)) {"Folder is outside its granted storage location."}
        val parts=target.removePrefix(prefix).split('/')
        require(parts.all {it.isNotBlank() && it!="." && it!=".." && '\\' !in it})
        return parts.fold(root) {dir,name -> dir.findFile(name)?.takeIf {it.isDirectory} ?: error("Folder unavailable")}
    }
    suspend fun prepare(context: Context,uri: Uri,createLibrary: Boolean): DocumentFile=withContext(Dispatchers.IO) {
        require(uri.authority=="com.android.externalstorage.documents") {"Choose a folder in this device's storage."}
        var root=open(context,uri)
        require(!SystemFolders.excluded(root.name.orEmpty())) {"Choose the ROM library folder, not BIOS, saves or artwork."}
        require(root.canRead() && root.canWrite()) {"Allow read and write access to the ROM folder."}
        fun directory(parent: DocumentFile,name: String,alias: Boolean=false): DocumentFile {
            val existing=child(context,parent,name,alias)
            val entry=existing ?: parent.createDirectory(name) ?: error("Could not create $name")
            require(entry.isDirectory && (existing!=null || entry.name==name)) {"$name already exists as a file or cannot be created."}
            return entry
        }
        if(createLibrary)root=directory(directory(root,"RetrOS"),"ROMs")
        require(SystemFolders.system(root.name.orEmpty())==null) {"Choose the parent ROMs folder, not an individual console folder."}
        ensureFolders(context,root,RomFolderCatalog.names)
        ensureMediaFolders(context,root)
        root
    }

    suspend fun ensureMediaFolders(context: Context, root: DocumentFile)=withContext(Dispatchers.IO) {
        fun children(parent: Uri): List<Pair<String,Uri>> {
            val uri=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent))
            return context.contentResolver.query(uri,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_MIME_TYPE),null,null,null)?.use { c->
                buildList { while(c.moveToNext()) if(c.getString(2)==DocumentsContract.Document.MIME_TYPE_DIR)
                    add(c.getString(0) to DocumentsContract.buildDocumentUriUsingTree(parent,c.getString(1))) }
            } ?: error("Cannot read ROM folders.")
        }
        for((name,dir) in children(root.uri)) {
            currentCoroutineContext().ensureActive()
            if(SystemFolders.excluded(name) || RomFolderCatalog.names.none { RomFolderCatalog.sameName(it,name) }) continue
            val present=children(dir).map { it.first.lowercase(Locale.ROOT) }.toSet()
            for(media in GameMedia.folders.filterNot(present::contains))
                checkNotNull(DocumentsContract.createDocument(context.contentResolver,dir,DocumentsContract.Document.MIME_TYPE_DIR,media)) {"Could not create $media in $name."}
        }
    }

    /** Add missing named directories without renaming, moving or overwriting content. */
    internal suspend fun ensureFolders(context: Context,root: DocumentFile,names: List<String>)=withContext(Dispatchers.IO) {
        require(root.canRead() && root.canWrite()) {"Allow read and write access to the ROM folder."}
        require(names.all {it.isNotBlank() && it!="." && it!=".." && '/' !in it && '\\' !in it && it.none(Char::isISOControl)}) {"Invalid ROM folder name."}
        val requested=names.distinctBy {it.lowercase(Locale.ROOT)}
        val existing=mutableMapOf<String,MutableList<String?>>()
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(root.uri,DocumentsContract.getDocumentId(root.uri))
        context.contentResolver.query(children,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE),null,null,null)?.use {cursor ->
            val name=cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val type=cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            var count=0
            while(cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                check(++count<=100000) {"Folder contains too many entries."}
                val value=cursor.getString(name) ?: error("Storage returned an unnamed entry")
                existing.getOrPut(value.lowercase(Locale.ROOT)) {mutableListOf()}.add(cursor.getString(type))
            }
        } ?: error("Cannot read destination folder. Re-grant storage access.")
        // Check all collisions before creating any folders. Unknown MIME types fail closed.
        requested.forEach {name -> existing.filterKeys {RomFolderCatalog.sameName(it,name)}.values.flatten().takeIf {it.isNotEmpty()}?.let {entries ->
            require(entries.size==1 && entries.single()==DocumentsContract.Document.MIME_TYPE_DIR) {"$name already exists as a file or has duplicate names. Existing content was kept."}
        }}
        for(name in requested) {
            currentCoroutineContext().ensureActive()
            val legacy=existing.keys.singleOrNull {RomFolderCatalog.sameName(it,name)}
            if(legacy!=null) {
                // Empty legacy folders can be made readable without changing game paths or playlists.
                if(!legacy.equals(name,true)) {
                    val directory=child(context,root,legacy)
                    if(directory!=null) {
                        val childrenUri=DocumentsContract.buildChildDocumentsUriUsingTree(directory.uri,DocumentsContract.getDocumentId(directory.uri))
                        val empty=context.contentResolver.query(childrenUri,arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),null,null,null)?.use {!it.moveToFirst()}==true
                        if(empty)directory.renameTo(name)
                    }
                }
                continue
            }
            val created=root.createDirectory(name) ?: error("Could not create $name")
            require(created.isDirectory && created.name==name) {"Storage could not create the exact folder $name."}
        }
    }
}
