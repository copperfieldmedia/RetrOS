package org.retros.console.library

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import org.retros.console.data.*
import org.retros.console.model.*
import java.util.UUID
import java.util.Locale

data class FileOperation(val running: Boolean=false,val message: String="",val completed: Int=0,val total: Int=0)
data class DeleteRomPlan(val token: String,val titles: List<String>,val files: List<String>,val bytes: Long,val keptShared: Int)

class LibraryFiles(private val context: Context,private val settings: SettingsRepository,private val library: LibraryRepository) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val state=MutableStateFlow(FileOperation());val progress=state.asStateFlow()
    private var job: Job?=null
    private val partials=ImportPartials(context)
    init {scope.launch {LibraryStorage.lock.withLock {partials.recover()}}}
    private data class Planned(val preview: DeleteRomPlan,val games: List<Game>,val entries: List<LibraryStorage.Entry>,val expires: Long)
    private val plans=linkedMapOf<String,Planned>()
    private fun key(value: String)=value.lowercase(Locale.ROOT)
    private suspend fun references(entries: List<LibraryStorage.Entry>): Map<String,List<String>> {
        val result=mutableMapOf<String,List<String>>()
        for(entry in entries.filter {it.path.substringAfterLast('.').lowercase() in DiscSet.descriptors}) {
            require(entry.size<=1024*1024) {"Disc descriptor is too large."}
            val text=context.contentResolver.openInputStream(entry.uri)?.use {org.retros.console.online.readBounded(it,1024*1024).toString(Charsets.UTF_8)} ?: error("Disc descriptor unavailable")
            result[key(entry.path)]=DiscSet.references(entry.path,text).map(::key)
        }
        return result
    }
    private fun closure(path: String,refs: Map<String,List<String>>,depth: Int=0,chain: Set<String> = emptySet()): Set<String> {
        require(depth<16 && path !in chain) {"Circular or excessively nested disc playlist."}
        return setOf(path)+refs[path].orEmpty().flatMap {closure(it,refs,depth+1,chain+path)}
    }
    suspend fun planDelete(ids: List<String>): DeleteRomPlan=withContext(Dispatchers.IO) {LibraryStorage.lock.withLock {
        val plan=resolveDelete(ids)
        synchronized(plans){plans.entries.removeAll {it.value.expires<System.currentTimeMillis()};while(plans.size>=8)plans.remove(plans.keys.first());plans[plan.preview.token]=plan}
        plan.preview
    }}
    private suspend fun resolveDelete(ids: List<String>): Planned {
        require(ids.isNotEmpty() && ids.size<=100) {"Select between 1 and 100 games."}
        val games=ids.distinct().map {id->library.games.value.find {it.id==id && !it.missing && !it.demo} ?: error("Game no longer available")}
        require(games.none {org.retros.console.emulation.runtime.NativeLaunchSessions.activeGame(it.id)}) {"Exit the running game before deleting its ROM files."}
        require(games.all {it.root.startsWith("content://")}) {"This game is not a ROM file."}
        val selected=mutableListOf<LibraryStorage.Entry>();val labels=mutableMapOf<Uri,String>();var kept=0
        for((root,group) in games.groupBy {it.root}) {
            require(settings.settings.first().folders.any {it.uri==root}) {"Source is no longer granted."}
            val entries=LibraryStorage.inventory(context,RomFolders.open(context,Uri.parse(root)));val byPath=entries.associateBy {key(it.path)}
            val refs=references(entries);val paths=group.map {key(it.relativePath)}.toSet()
            for(game in group)require(byPath[key(game.relativePath)]?.uri?.toString()==game.uri) {"Game moved. Refresh the library and try again."}
            val wiiu=library.games.value.filter {it.root==root && it.systemId=="wiiu" && !it.missing}.map {key(it.relativePath)}.toSet()
            fun owned(path: String)=if(path in wiiu)WiiUTitle.companions(path,byPath.keys).toSet() else closure(path,refs)
            val wanted=paths.flatMap(::owned).toSet()
            // A descriptor or independent library entry outside this selection owns its companions too.
            val otherRoots=(refs.keys+library.games.value.filter {it.root==root && !it.missing && it.id !in ids}.map {key(it.relativePath)}).toSet()-wanted+(wiiu-paths)
            val shared=otherRoots.flatMap(::owned).toSet()
            require(paths.none {it in shared}) {"Another game or playlist uses these files. Select both to delete them together."}
            kept+=(wanted intersect shared).size
            for(path in wanted-shared) {
                val entry=byPath[path] ?: continue // absent tracks cannot be deleted
                require(LibraryStorage.document(context,entry).canWrite()) {"This source is read-only. Re-grant write access to delete ROMs."}
                selected+=entry;labels[entry.uri]="${settings.settings.first().folders.first {it.uri==root}.name} / ${entry.path}"
            }
        }
        val unique=selected.distinctBy {it.uri};require(unique.isNotEmpty()) {"No ROM files remain."}
        val token=UUID.randomUUID().toString();val preview=DeleteRomPlan(token,games.map {it.title},unique.map {labels.getValue(it.uri)},unique.sumOf {it.size},kept)
        return Planned(preview,games,unique,System.currentTimeMillis()+5*60_000)
    }
    suspend fun delete(token: String): Int=withContext(Dispatchers.IO) {LibraryStorage.lock.withLock {
        val plan=synchronized(plans){plans.remove(token)} ?: throw IllegalArgumentException("Confirmation expired. Review the files again.")
        require(plan.expires>=System.currentTimeMillis()) {"Confirmation expired. Review the files again."}
        val folders=settings.settings.first().folders.map {it.uri}.toSet()
        require(plan.games.all {it.root in folders && library.games.value.any {g->g.id==it.id && g.uri==it.uri && g.relativePath==it.relativePath && !g.missing}}) {"Library changed. Review the files again."}
        // A newly added/edited playlist may now own a track shown in the confirmation.
        val current=resolveDelete(plan.games.map {it.id})
        require(current.entries.toSet()==plan.entries.toSet() && current.preview.keptShared==plan.preview.keptShared) {"Disc files changed. Review the files again."}
        // Validate the entire plan before the first irreversible operation.
        for(entry in plan.entries) {
            val file=LibraryStorage.document(context,entry)
            require(file.exists() && file.canWrite() && file.length()==entry.size && file.lastModified()==entry.modified) {"A file changed. Review the files again."}
        }
        var deleted=0
        try {
            for(entry in plan.entries) {currentCoroutineContext().ensureActive();require(LibraryStorage.document(context,entry).delete()) {"Some files could not be deleted. Refresh and review the remaining files."};deleted++}
        } finally {
            withContext(NonCancellable) {for(game in plan.games)if(!DocumentFile.fromSingleUri(context,Uri.parse(game.uri))!!.exists())library.update(game.id){it.copy(missing=true)}}
        }
        deleted
    }}
    @Synchronized fun import(source: Uri,system: String="unknown",complete: ()->Unit) {
        require(job?.isActive!=true) {"An import is already running."}
        state.value=FileOperation(true,"Reading source…")
        job=scope.launch {
            try {copy(source,system);state.value=state.value.copy(running=false,message="Import complete. Games are being indexed.")}
            catch(e: CancellationException){state.value=state.value.copy(running=false,message="Import stopped. Completed files were kept.");throw e}
            catch(e: Exception){state.value=state.value.copy(running=false,message=if(e is IllegalArgumentException)e.message.orEmpty() else "Import stopped. Check source access and free storage. Completed files were kept.")}
            finally {withContext(NonCancellable+Dispatchers.Main.immediate){complete()}}
        }
    }
    fun cancel(){job?.cancel()}
    internal suspend fun copy(source: Uri,system: String)=LibraryStorage.lock.withLock {copyLocked(source,system)}
    private suspend fun copyLocked(source: Uri,system: String) {
        partials.recover()
        val current=settings.settings.first();val destination=current.values["rom_library"].orEmpty()
        require(destination.isNotBlank()) {"Create a RetrOS ROM library in device storage before importing."}
        val targetUri=Uri.parse(destination)
        require(targetUri.authority=="com.android.externalstorage.documents" && RomFolders.documentId(targetUri).substringBefore(':') in setOf("primary","home")) {"Choose an internal-storage ROM library for imports."}
        require(!RomFolders.overlaps(source,targetUri)) {"Source and destination must be separate folders."}
        val root=RomFolders.open(context,source);val target=RomFolders.open(context,targetUri)
        require(target.canWrite()) {"Grant write access to the RetrOS ROM library."}
        val files=LibraryStorage.inventory(context,root,includeMedia=true);val byPath=files.associateBy {key(it.path)};val refs=references(files)
        val rootName=root.name.orEmpty()
        val candidates=files.filter {it.path.split('/').dropLast(1).none {p->p.lowercase() in GameMedia.folders} && it.path.substringAfterLast('.').lowercase() in Systems.knownExtensions}
        val referenced=refs.values.flatten().toSet();val launchers=candidates.filter {key(it.path) !in referenced}
        val routed=linkedMapOf<String,Pair<LibraryStorage.Entry,String>>()
        for(file in launchers) {
            val console=SystemFolders.detect(file.path,rootName,system)
            if(console=="wiiu" && !WiiUTitle.launcher(file.path))continue
            val parts=file.path.split('/');val knownWrapper=parts.size>1 && SystemFolders.system(parts.first())==console
            val wrapper=if(knownWrapper)parts.first()+"/" else ""
            val set=if(console=="wiiu") WiiUTitle.companions(key(file.path),byPath.keys).toSet() else closure(key(file.path),refs)
            // Retain a shared parent when a descriptor intentionally references a sibling folder.
            val strip=wrapper.takeIf {w->set.all {it.startsWith(key(w))}}.orEmpty()
            val consoleDir=SystemFolders.folderName(console)
            for(path in set) {
                val entry=byPath[path] ?: throw IllegalArgumentException("A disc set is incomplete: $path")
                val relative=if(strip.isBlank())entry.path else entry.path.substring(strip.length)
                val output="$consoleDir/$relative"
                routed.putIfAbsent(key(output),entry to output)?.let {previous->require(previous.first.uri==entry.uri) {"Two source files map to $output. Import their folders separately."}}
            }
        }
        for(entry in files) {
            val parts=entry.path.split('/')
            val folder=parts.dropLast(1).indexOfFirst {it.lowercase() in GameMedia.folders}
            if(folder<0 || GameMedia.candidate("",parts[folder],parts.drop(folder+1).joinToString("/"),entry.uri.toString())==null) continue
            val platform=SystemFolders.detect(entry.path,rootName,system)
            if(platform=="unknown")continue
            val path=SystemFolders.folderName(platform)+"/"+parts.drop(folder).joinToString("/")
            routed.putIfAbsent(key(path),entry to path)
        }
        require(routed.isNotEmpty()) {"No supported ROM files were found."}
        state.value=FileOperation(true,"Copying ROMs…",0,routed.size)
        var skipped=0
        for((entry,path) in routed.values) {
            currentCoroutineContext().ensureActive();state.value=state.value.copy(message="Copying ${entry.path}")
            val parts=LibraryStorage.parts(path);var directory=target
            for((i,name) in parts.dropLast(1).withIndex())directory=(RomFolders.child(context,directory,name,systemAlias=i==0) ?: directory.createDirectory(name) ?: error("Cannot create destination")).also {require(it.isDirectory)}
            val existing=RomFolders.child(context,directory,parts.last())
            if(existing!=null) {
                require(existing.isFile && (entry.size==0L || existing.length()==entry.size) && LibraryStorage.hash(context,existing.uri)==LibraryStorage.hash(context,entry.uri)) {"A different file already exists at $path. It was kept. Rename the source or choose a separate folder."}
                skipped++
            }else {
                val temp=directory.createFile("application/octet-stream",".retros-part-${UUID.randomUUID()}") ?: error("Cannot create destination")
                val originalUri=temp.uri
                var adopted=false
                try {
                    partials.remember(temp)
                    val digest=java.security.MessageDigest.getInstance("SHA-256");var copied=0L
                    context.contentResolver.openInputStream(entry.uri)?.use {input->context.contentResolver.openOutputStream(temp.uri,"wt")?.use {output->
                        val buffer=ByteArray(256*1024);while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;copied+=n;require(copied<=64L*1024*1024*1024 && (entry.size==0L || copied<=entry.size)) {"Source changed or exceeds 64 GB."};digest.update(buffer,0,n);output.write(buffer,0,n)}
                    } ?: error("Destination unavailable")} ?: error("Source unavailable")
                    require((entry.size==0L || copied==entry.size) && LibraryStorage.hash(context,temp.uri)==digest.digest().joinToString(""){"%02x".format(it)}) {"Copy verification failed."}
                    require(RomFolders.child(context,directory,parts.last())==null) {"Destination appeared during import. Existing file was kept."}
                    val renamed=temp.renameTo(parts.last())
                    if(!renamed || temp.name!=parts.last()) {
                        val completed=RomFolders.child(context,directory,parts.last())
                        require(completed?.isFile==true && completed.length()==copied && LibraryStorage.hash(context,completed.uri)==LibraryStorage.hash(context,entry.uri)) {"Could not finish copied file."}
                    }
                    adopted=true;partials.forget(originalUri)
                }finally {if(!adopted)runCatching {if(temp.name?.startsWith(".retros-part-")==true && temp.delete())partials.forget(originalUri)}}
            }
            state.value=state.value.copy(completed=state.value.completed+1,message="${state.value.completed+1} / ${routed.size} files · $skipped already present")
        }
    }
}
