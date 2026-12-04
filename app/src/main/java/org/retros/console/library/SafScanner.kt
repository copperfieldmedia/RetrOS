package org.retros.console.library

import java.io.File
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import org.retros.console.data.LibraryRepository
import org.retros.console.emulation.runtime.NativeFirmwareFiles
import org.retros.console.model.*
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class SafScanner(private val context: Context, private val repository: LibraryRepository) {
    private val state=MutableStateFlow(ScanProgress())
    val progress=state.asStateFlow()
    private var job: Job?=null
    private val sourceEdits=Mutex()
    private var editingSources=false
    /** Finish cancellation before changing a root, so an old scan cannot recreate removed rows. */
    suspend fun <T> editSources(block: suspend ()->T): T=sourceEdits.withLock {
        val previous=synchronized(this) {editingSources=true;job}
        try {
            previous?.cancelAndJoin()
            LibraryStorage.lock.withLock {block()}
        } finally {synchronized(this) {editingSources=false}}
    }
    @Synchronized fun start(scope: CoroutineScope, folders: List<LibraryFolder>,quick: Boolean=false): Boolean {
        if(editingSources || job?.isCompleted==false) return false
        job=scope.launch(Dispatchers.IO) {
            state.value=ScanProgress(running=true,message="Discovering files…")
            var failed=0
            try {
                for(folder in folders) {
                    try {LibraryStorage.lock.withLock {scanFolder(folder,quick)}}
                    catch(e: CancellationException){throw e}
                    catch(_: Exception) {
                        failed++
                        // Keep history for reconnect, but remove unavailable entries from the UI.
                        // An interrupted child query must not delete metadata or affect other roots.
                        if(!runCatching {val root=RomFolders.open(context,Uri.parse(folder.uri));root.exists() && root.canRead()}.getOrDefault(false))repository.sourceUnavailable(folder.uri)
                        state.value=state.value.copy(errors=(state.value.errors+"${folder.name}: scan incomplete. Check source access and disc descriptors.").takeLast(100))
                    }
                }
                state.value=state.value.copy(running=false,message=if(failed==0)"Scan complete · ${state.value.found} games" else "Scan stopped for $failed sources · ${state.value.found} games indexed from available sources")
            } catch(e: CancellationException) { state.value=state.value.copy(running=false,message="Scan cancelled. Completed folders were saved."); throw e }
            catch(e: Exception) { state.value=state.value.copy(running=false,message="Scan stopped. Reconnect your storage and grant folder access again.",errors=state.value.errors+"Storage could not be read. No incomplete folder was committed.") }
        }
        return true
    }
    fun cancel() { job?.cancel() }
    private data class Entry(val file: DocumentFile,val path: String,val size: Long,val modified: Long)
    private suspend fun importFirmware(folder: DocumentFile) {
        try {
            val result = NativeFirmwareFiles.importFolder(context, folder)
            if (result.failed.isNotEmpty()) state.value = state.value.copy(errors =
                (state.value.errors + result.failed.map { "BIOS folder: could not import $it" }).takeLast(100))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            state.value = state.value.copy(errors = (state.value.errors + "The BIOS folder could not be read.").takeLast(100))
        }
    }
    private suspend fun scanFolder(folder: LibraryFolder,quick: Boolean) {
        val root=RomFolders.open(context,Uri.parse(folder.uri))
        check(root.exists() && root.canRead()) { "Permission lost" }
        val rootName=root.name.orEmpty()
        if(SystemFolders.excluded(rootName)) {
            if(SystemFolders.firmwareFolder(rootName))importFirmware(root)
            repository.removeRoot(folder.uri)
            return
        }
        val entries=mutableListOf<Entry>()
        val media=mutableListOf<MediaCandidate>()
        val allPaths=mutableSetOf<String>()
        val visited=mutableSetOf<String>()
        var discovered=0
        suspend fun walk(dir: DocumentFile,prefix: String,depth: Int) {
            currentCoroutineContext().ensureActive()
            check(depth < 64 && visited.size < 100000) { "Folder exceeds safe indexing limits" }
            if(!visited.add(dir.uri.toString())) return
            check(dir.canRead()) { "Unreadable folder" }
            // Query directly: DocumentFile.listFiles silently returns an empty array on provider failure.
            val children=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(dir.uri,android.provider.DocumentsContract.getDocumentId(dir.uri))
            val files=mutableListOf<Triple<DocumentFile,String,Boolean>>()
            val metadata=mutableMapOf<String,Pair<Long,Long>>()
            val projection=arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,android.provider.DocumentsContract.Document.COLUMN_SIZE,android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            StorageQuery.read(context,children,projection)?.use { cursor ->
                while(cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    check(++discovered <= 100000) { "Folder exceeds safe indexing limits" }
                    val uri=android.provider.DocumentsContract.buildDocumentUriUsingTree(dir.uri,cursor.getString(0))
                    val name=cursor.getString(1) ?: error("Unnamed document")
                    require(name.isNotBlank() && name !in setOf(".","..") && '/' !in name && '\\' !in name)
                    LibraryStorage.validateChild(context,dir.uri,uri,name)
                    DocumentFile.fromSingleUri(context,uri)?.let {files+=Triple(it,name,cursor.getString(2)==android.provider.DocumentsContract.Document.MIME_TYPE_DIR)}
                    metadata[uri.toString()]=cursor.getLong(3) to cursor.getLong(4)
                }
            } ?: error("Provider unavailable")
            for((file,name,directory) in files) {
                currentCoroutineContext().ensureActive()
                val path=if(prefix.isEmpty()) name else "$prefix/$name"
                if(directory) {
                    if(name.lowercase() in GameMedia.folders) {
                        for(entry in LibraryStorage.inventory(context,file,includeMedia=name.equals("guides",true))) {
                            if('/' !in entry.path || name.equals("guides",true)) GameMedia.candidate(prefix,name,entry.path,entry.uri.toString())?.let(media::add)
                        }
                    } else if(SystemFolders.firmwareFolder(name))importFirmware(file)
                    else if(!SystemFolders.excluded(name))walk(file,path,depth+1)
                }
                else {
                    check(allPaths.size < 100000) { "Too many files" }
                    allPaths += path.lowercase()
                    state.value=state.value.copy(visited=state.value.visited+1,message="Inspecting storage · ${state.value.visited+1} files")
                    if(name.substringAfterLast('.',"").lowercase() in Systems.knownExtensions &&
                        (SystemFolders.detect(path,folder.name,folder.systemId)!="wiiu" || WiiUTitle.launcher(path))) {
                        val (size,modified)=metadata.getValue(file.uri.toString());entries += Entry(file,path,size,modified)
                    }
                }
            }
        }
        walk(root,"",0)
        val referenced=mutableSetOf<String>()
        for(entry in entries.filter { it.path.substringAfterLast('.').lowercase() in DiscSet.descriptors }) {
            currentCoroutineContext().ensureActive()
            check(entry.size <= 1024*1024) { "Descriptor too large" }
            val text=context.contentResolver.openInputStream(entry.file.uri)?.use { org.retros.console.online.readBounded(it,1024*1024).toString(Charsets.UTF_8) } ?: error("Descriptor inaccessible")
            val refs=DiscSet.references(entry.path,text)
            referenced += refs.map { it.lowercase() }
            if(refs.any { ref -> ref.lowercase() !in allPaths }) state.value=state.value.copy(errors=state.value.errors+"A disc set references missing files; inspect its source folder.")
        }
        val old=repository.games.value.filter { it.root == folder.uri }.associateBy { it.uri }
        val games=mutableListOf<Game>()
        for(entry in entries.filter { it.path.lowercase() !in referenced }) {
            currentCoroutineContext().ensureActive()
            val uri=entry.file.uri.toString()
            val previous=old[uri]
            val sha=if(previous != null && previous.size == entry.size && previous.modified == entry.modified && (entry.modified != 0L || quick)) previous.sha256 else hash(entry.file.uri)
            var system=SystemFolders.detect(entry.path,rootName,folder.systemId)
            val extension=entry.path.substringAfterLast('.').lowercase(java.util.Locale.ROOT)
            val contentFormat=when {
                extension=="cp2" -> "cp2"
                previous?.contentFormat?.isNotEmpty()==true && previous.sha256==sha -> previous.contentFormat
                system in setOf("arcade","unknown") && extension in setOf("zip","7z") && entry.size<=org.retros.console.emulation.runtime.DingooCps2.MAX_CONTAINER ->
                    when(runCatching { org.retros.console.emulation.runtime.Cps2Content.detect(context,entry.file.uri,extension) }.getOrNull()) {
                        true -> "cp2"
                        false -> if(system=="arcade") extension else ""
                        null -> ""
                    }
                else -> ""
            }
            if(contentFormat=="cp2" && system=="unknown" && !SystemFolders.conflicting(entry.path,rootName))system="arcade"
            if(entry.path.endsWith(".zip",true) && system == "unknown" && !SystemFolders.conflicting(entry.path,rootName)) {
                val candidates=mutableSetOf<String>()
                var count=0
                var expanded=0L
                var complete=true
                context.contentResolver.openInputStream(entry.file.uri)?.let { stream -> ZipInputStream(stream).use { zip ->
                    var z=zip.nextEntry
                    val buffer=ByteArray(8192)
                    while(z != null) {
                        currentCoroutineContext().ensureActive()
                        if(++count > 256) {complete=false;break}
                        if(!z.isDirectory) candidates += Systems.detect(z.name)
                        // nextEntry() drains the current member implicitly. Read it ourselves
                        // so cancellation and the cumulative expansion budget cover actual bytes,
                        // including entries whose header omits or misstates the expanded size.
                        while(true) {
                            currentCoroutineContext().ensureActive()
                            val n=zip.read(buffer)
                            if(n<0) break
                            expanded+=n
                            if(expanded>16L*1024*1024) {complete=false;break}
                        }
                        if(!complete) break
                        z=zip.nextEntry
                    }
                } }
                system=if(complete) candidates.singleOrNull()?.takeIf { it != "unknown" } ?: "unknown" else "unknown"
            }
            val arcade=if(system in setOf("arcade","neogeo") && entry.path.endsWith(".zip",true))ArcadeCatalog.load(context).find(entry.path) else null
            if(arcade?.bios==true)continue
            val filename=entry.path.substringAfterLast('/').substringBeforeLast('.')
            val title=arcade?.title ?: if(system=="wiiu") WiiUTitle.displayTitle(entry.path,filename) else filename
            games += Game(id=java.util.UUID.randomUUID().toString(),title=title,systemId=system,uri=uri,root=folder.uri,relativePath=entry.path,size=entry.size,modified=entry.modified,sha256=sha,contentFormat=contentFormat)
            state.value=state.value.copy(found=state.value.found+1,message="Indexing · ${state.value.found+1} games")
        }
        currentCoroutineContext().ensureActive()
        val overlayRoot=File(context.getExternalFilesDir("library-media") ?: context.filesDir,".")
        val useOverlay=overlayRoot.list()?.isNotEmpty()==true
        val indexed=GameMedia.associate(games,media)
        repository.commitScan(folder.uri,if(!useOverlay)indexed else indexed.map {game->
            val extras=GameMedia.localFiles(context,game)
            if(extras.isEmpty())game else game.copy(media=GameMedia.encode(GameMedia.decode(game.media)+extras))
        })
        if(games.groupBy { it.sha256 }.any { it.key.isNotEmpty() && it.value.size>1 }) state.value=state.value.copy(errors=state.value.errors+"Duplicate file content detected. Both entries were kept for review.")
    }
    private suspend fun hash(uri: Uri): String {
        val digest=MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input -> val buffer=ByteArray(256*1024); while(true) { currentCoroutineContext().ensureActive(); val n=input.read(buffer); if(n<0) break; digest.update(buffer,0,n) } } ?: error("File unavailable")
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
