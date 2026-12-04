package org.retros.console.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import java.security.MessageDigest
import java.util.Locale

/** Serialises app-owned file mutations with scans; grants remain the authority. */
object LibraryStorage {
    val lock=Mutex()
    data class Entry(val path: String,val uri: Uri,val size: Long,val modified: Long)
    fun validateChild(context: Context,parent: Uri,child: Uri,name: String) {
        val id=Docs.getDocumentId(parent);val prefix=if(id.endsWith(':'))id else "$id/";val childId=Docs.getDocumentId(child)
        if(parent.authority=="com.android.externalstorage.documents" || childId.startsWith(prefix))
            require(childId.startsWith(prefix) && childId.removePrefix(prefix)==name) {"Storage returned a file outside this folder."}
        else if(android.os.Build.VERSION.SDK_INT>=29)
            require(Docs.isChildDocument(context.contentResolver,parent,child)) {"Storage returned a file outside this folder."}
        else {
            // Opaque document IDs need the provider's ancestry, not a string-prefix guess.
            // findDocumentPath is public from API 26; isChildDocument only from API 29.
            val ancestry=Docs.findDocumentPath(context.contentResolver,child)?.path.orEmpty()
            require(ancestry.lastOrNull()==childId && id in ancestry.dropLast(1)) {"Storage could not verify this file belongs to the selected folder."}
        }
    }
    fun parts(path: String): List<String> {
        require(path.length in 1..4096 && !path.startsWith('/') && '\\' !in path && ':' !in path && path.none(Char::isISOControl)) {"Invalid file path."}
        return path.split('/').also {require(it.all {p->p.isNotBlank() && p !in setOf(".","..")}) {"Invalid file path."}}
    }
    suspend fun inventory(context: Context,root: DocumentFile,includeFirmwareFolders: Boolean=false,includeMedia: Boolean=false): List<Entry> {
        require(root.exists() && root.canRead()) {"Source unavailable. Reconnect it or grant access again."}
        val rootNames=listOfNotNull(root.name)
        val result=mutableListOf<Entry>();val visited=mutableSetOf<String>();var count=0
        suspend fun walk(uri: Uri,prefix: String,depth: Int) {
            currentCoroutineContext().ensureActive();require(depth<64 && visited.add(uri.toString())) {"Folder nesting is invalid."}
            val children=Docs.buildChildDocumentsUriUsingTree(uri,Docs.getDocumentId(uri))
            val directories=mutableListOf<Pair<Uri,String>>()
            StorageQuery.read(context,children,arrayOf(Docs.Document.COLUMN_DOCUMENT_ID,Docs.Document.COLUMN_DISPLAY_NAME,Docs.Document.COLUMN_MIME_TYPE,Docs.Document.COLUMN_SIZE,Docs.Document.COLUMN_LAST_MODIFIED))?.use {cursor ->
                while(cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive();require(++count<=100000) {"Too many files in this source."}
                    val name=cursor.getString(1) ?: error("Unnamed storage entry");parts(name)
                    val path=if(prefix.isEmpty())name else "$prefix/$name"
                    val child=Docs.buildDocumentUriUsingTree(uri,cursor.getString(0))
                    validateChild(context,uri,child,name)
                    if(cursor.getString(2)==Docs.Document.MIME_TYPE_DIR) {
                        val media=name.lowercase(Locale.ROOT) in GameMedia.folders
                        val gameResource=media && path.split('/').let {WiiUTitle.resourceFolder(it) || WiiUTitle.resourceFolder(rootNames+it)}
                        if(!SystemFolders.excluded(name) || includeFirmwareFolders && SystemFolders.firmwareFolder(name) ||
                            media && (includeMedia || gameResource)) directories+=child to path
                    }
                    else if(!name.startsWith('.'))result+=Entry(path,child,cursor.getLong(3),cursor.getLong(4))
                }
            } ?: error("Source could not be read completely")
            for((child,path) in directories)walk(child,path,depth+1)
        }
        walk(root.uri,"",0)
        require(result.groupBy {it.path.lowercase(Locale.ROOT)}.none {it.value.size>1}) {"Source has ambiguous file names."}
        return result
    }
    fun document(context: Context,entry: Entry)=DocumentFile.fromSingleUri(context,entry.uri) ?: error("File unavailable")
    suspend fun hash(context: Context,uri: Uri): String {
        val digest=MessageDigest.getInstance("SHA-256");val buffer=ByteArray(256*1024)
        context.contentResolver.openInputStream(uri)?.use {input->while(true) {
            currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)
        }} ?: error("File unavailable")
        return digest.digest().joinToString("") {"%02x".format(it)}
    }
}
