package org.retros.console.online

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract as Docs
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.retros.console.data.LibraryRepository
import org.retros.console.emulation.runtime.NativeCore
import org.retros.console.emulation.runtime.NativeDiscContent
import org.retros.console.emulation.runtime.NativeStagingDirectories
import org.retros.console.library.DiscSet
import org.retros.console.model.*
import java.io.File
import java.util.zip.ZipInputStream

object RomAchievements {
    private val lock=Mutex()
    val status=kotlinx.coroutines.flow.MutableStateFlow("")
    private val digest=Regex("[a-f0-9]{32}")
    private val archiveOwners = NativeStagingDirectories()
    private val oldCopyName = Regex("""[a-f0-9]{24}--?[0-9]+\.disc""")
    private var recoveredArchiveRoot: File? = null

    @Synchronized internal fun archiveDirectory(ctx: Context): File {
        val root = File(ctx.cacheDir, "achievement-discs").canonicalFile
        require(root.parentFile == ctx.cacheDir.canonicalFile)
        val folder = archiveOwners.directory(root, File(ctx.noBackupFilesDir, "achievement-identification"))
        if (recoveredArchiveRoot != root) {
            // Earlier versions staged directly in this folder. Reuse the disc owner's guarded cleanup.
            root.listFiles()?.forEach { copy ->
                if (copy.isDirectory && oldCopyName.matches(copy.name) && copy.canonicalFile == copy) {
                    val moved = File(folder, copy.name)
                    if (!moved.exists() && copy.renameTo(moved)) NativeDiscContent.cleanup(moved)
                }
            }
            recoveredArchiveRoot = root
        }
        return folder
    }

    private fun fdHash(console:Int,files:List<Pair<String,ParcelFileDescriptor>>):String? {
        val first=files.firstOrNull() ?: return null
        if(console==1 && first.first.endsWith(".smd",true)){
            val normal=ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(first.second.fileDescriptor)).use(::smdHash)
            if(normal!=null)return normal
        }
        return NativeCore.achievementHash(console,files.map {"/game/"+it.first}.toTypedArray(),files.map {it.second.fd}.toIntArray())?.lowercase()?.takeIf(digest::matches)
    }

    // SMD copier images store odd bytes before even bytes inside each 16 KiB block.
    // The public achievement catalogue identifies the original Mega Drive cartridge bytes.
    internal fun smdHash(source:java.io.InputStream):String? {
        val input=java.io.DataInputStream(source.buffered())
        val header=ByteArray(512);val packed=ByteArray(16384);val raw=ByteArray(packed.size)
        val md5=java.security.MessageDigest.getInstance("MD5")
        var total=0
        try {
            input.readFully(header)
            if(String(header,0x100,4,Charsets.US_ASCII)=="SEGA")return null
            while(true){
                val first=input.read();if(first<0)break
                packed[0]=first.toByte();input.readFully(packed,1,packed.size-1)
                for(i in 0 until 8192){raw[2*i]=packed[8192+i];raw[2*i+1]=packed[i]}
                if(total==0 && String(raw,0x100,4,Charsets.US_ASCII)!="SEGA")return null
                total+=raw.size;if(total>org.retros.console.emulation.runtime.NativeContent.MAX_BYTES)return null
                md5.update(raw)
            }
        }catch(_:java.io.EOFException){return null}
        return if(total==0)null else md5.digest().joinToString(""){"%02x".format(it)}
    }

    fun stagedHash(console:Int,path:String,original:String):String? {
        val main=File(path);if(!main.isFile)return null
        val folder=main.canonicalFile.parentFile ?: return null
        val files=linkedMapOf<String,File>()
        fun add(name:String,file:File){
            if(files.containsKey(name))return
            require(files.size<128 && file.canonicalFile.toPath().startsWith(folder.toPath()))
            files[name]=file
            if(name.substringAfterLast('.').lowercase() in DiscSet.descriptors){
                require(file.length()<=1024*1024)
                for(ref in DiscSet.references(name,file.readText()))add(ref,File(folder,ref))
            }
        }
        val name=if(console==27)original.substringAfterLast('/').ifBlank {main.name} else main.name
        add(name,main)
        val desc=mutableListOf<Pair<String,ParcelFileDescriptor>>()
        try{for((leaf,file) in files)desc.add(leaf to ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY))
            return fdHash(console,desc)
        }finally{desc.forEach{it.second.close()}}
    }

    fun identify(ctx:Context,g:Game,console:Int):String? {
        val uri=Uri.parse(g.uri);val base=g.relativePath.substringAfterLast('/');val ext=base.substringAfterLast('.').lowercase()
        if(console==27 && g.dingooCps2){
            val staged=org.retros.console.emulation.runtime.Cps2Content.stage(ctx,uri,ext,g.id,archiveDirectory(ctx)){false}
            return try{stagedHash(console,staged.path,File(staged.path).name)}finally{staged.cleanup()}
        }
        val formats=if(ext=="zip" || ext=="7z")Systems.byId(g.systemId).extensions +
            org.retros.console.emulation.runtime.NativeRuntime.manifest(ctx).cores.filter {g.systemId in it.systems}.flatMap {it.contentExtensions} else emptySet()
        if(ext=="zip" && console in setOf(18,62)){
            val folder=archiveDirectory(ctx)
            val staged=if(console==18) {
                NativeDiscContent.stageDsArchive(ctx,uri,g.id,folder)
            } else {
                NativeDiscContent.stageHandheldArchive(ctx,uri,g.id,folder,formats,NativeDiscContent.MAX_DISC_BYTES)
            }
            return try{stagedHash(console,staged.path,g.relativePath)}finally{staged.cleanup()}
        }
        if((ext=="zip" || ext=="7z") && console in setOf(12,16,19,21,40,41)){
            val folder=archiveDirectory(ctx)
            val staged=org.retros.console.emulation.runtime.NativeDiscArchive.stage(ctx,uri,g.id,ext,formats,folder)
            return try{stagedHash(console,staged.path,g.relativePath)}finally{staged.cleanup()}
        }
        val fds=mutableListOf<Pair<String,ParcelFileDescriptor>>();var temp:File?=null
        try {
            if(ext=="zip" && g.systemId !in setOf("arcade","neogeo")){
                ctx.contentResolver.openInputStream(uri)?.use {stream->ZipInputStream(stream.buffered()).use {z->
                    var count=0;var total=0L
                    while(true){val entry=z.nextEntry ?: break;if(++count>128)return null
                        if(entry.isDirectory)continue
                        val leaf=entry.name.substringAfterLast('/');val supported=leaf.substringAfterLast('.').lowercase() in formats
                        if(supported && temp!=null)return null
                        val file=if(supported)File.createTempFile("ra-hash-",".tmp",ctx.cacheDir).also{temp=it}else null
                        file?.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                val countRead = z.read(buffer)
                                if (countRead < 0) break
                                total += countRead
                                if (total > 96L * 1024 * 1024) return null
                                output?.write(buffer, 0, countRead)
                            }
                        }
                        if(file!=null)fds.add(leaf to ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY))
                    }
                }}
            }else{
                val fd=ctx.contentResolver.openFileDescriptor(uri,"r") ?: return null
                fds.add(base to fd)
                if(ext in setOf("cue","gdi","m3u")){
                    if(uri.authority!="com.android.externalstorage.documents")return null
                    val id=Docs.getDocumentId(uri).substringBeforeLast('/')
                    val seen=mutableSetOf(base)
                    fun addTracks(leaf:String,descriptor:Uri){
                        val parsed=ctx.contentResolver.openInputStream(descriptor)!!.use {readBounded(it,1024*1024).toString(Charsets.UTF_8)}
                        for(relative in DiscSet.references(leaf,parsed)){
                            if(!seen.add(relative))continue
                            require(seen.size<=128)
                            val child=Docs.buildDocumentUriUsingTree(uri,"$id/$relative")
                            val other=requireNotNull(ctx.contentResolver.openFileDescriptor(child,"r"))
                            fds.add(relative to other)
                            if(relative.substringAfterLast('.').lowercase() in DiscSet.descriptors)addTracks(relative,child)
                        }
                    }
                    addTracks(base,uri)
                }
            }
            return if(fds.isEmpty())null else fdHash(console,fds)
        } finally {fds.forEach {it.second.close()};temp?.delete()}
    }

    private val catalogueLock=Mutex()
    private suspend fun catalogue(ctx:Context,services:OnlineServices,console:Int,force:Boolean):Pair<JSONObject,Boolean> = catalogueLock.withLock {
        val file=File(File(ctx.filesDir,"achievement-catalog-v2").apply {mkdirs()},"$console.json")
        fun cached()=if(file.isFile)runCatching {JSONObject(file.readText())}.getOrNull() else null
        if(!force && file.isFile && System.currentTimeMillis()-file.lastModified()<7*86400000L)
            cached()?.let {return@withLock it to true}
        try {
            val fresh=services.raHashes(console)
            org.retros.console.emulation.runtime.SessionStorage.atomic(file,fresh.toString().toByteArray())
            fresh to true
        }catch(e:CancellationException){throw e}
        catch(e:Exception){cached()?.let {it to false} ?: throw e}
    }

    suspend fun checkGame(ctx:Context,repo:LibraryRepository,services:OnlineServices,g:Game):String=withContext(Dispatchers.IO){
        val console=Systems.byId(g.systemId).raId ?: return@withContext "This system has no RetroAchievements catalogue."
        val hash=identify(ctx,g,console) ?: return@withContext "This ROM could not be identified. Check its storage and disc files."
        val (known,fresh)=catalogue(ctx,services,console,false)
        val id=known.optInt(hash)
        repo.applyAchievements(mapOf(g.id to Triple(g.sha256,hash,id)))
        val result=if(id>0)"Compatible ROM · achievement set $id" else "This ROM version has no listed achievement set."
        if(fresh)result else "$result · saved catalogue"
    }

    internal fun scanStamp(games:List<Game>,updated:Map<String,Pair<String,Int>> = emptyMap()):Long {
        var stamp=709L
        for(g in games.sortedBy {it.id}) {
            val result=updated[g.id]
            stamp=31*stamp+g.id.hashCode()
            stamp=31*stamp+g.systemId.hashCode()
            stamp=31*stamp+g.uri.hashCode()
            stamp=31*stamp+g.relativePath.hashCode()
            stamp=31*stamp+g.size
            stamp=31*stamp+g.modified
            stamp=31*stamp+g.sha256.hashCode()
            stamp=31*stamp+(result?.first ?: g.raHash).hashCode()
            stamp=31*stamp+(result?.second ?: g.raGameId)
        }
        return stamp
    }

    suspend fun scan(ctx:Context,repo:LibraryRepository,services:OnlineServices,force:Boolean=false)=withContext(Dispatchers.IO){lock.withLock {
        val games=repo.games.value.filter {!it.demo && !it.missing && it.uri.startsWith("content:") && Systems.byId(it.systemId).raId!=null}
        if(games.isEmpty())return@withLock
        val cache=ctx.getSharedPreferences("ra-identification-v2",Context.MODE_PRIVATE)
        val stamp=scanStamp(games)
        val remaining=cache.getLong("next-scan-v1",0)-System.currentTimeMillis()
        if(!force && remaining in 1L..86_400_000L && cache.getLong("scan-stamp-v1",0)==stamp) {
            status.value=cache.getString("scan-summary-v1","").orEmpty()
            return@withLock
        }
        status.value="Checking RetroAchievements catalogues…"
        val identified=mutableMapOf<String,Pair<String,Int>>()
        var matches=0;var errors=0;var fileErrors=0
        for((system,list) in games.sortedByDescending {it.lastPlayed}.groupBy {it.systemId}){
            val console=Systems.byId(system).raId ?: continue
            val (catalog,fresh)=try{catalogue(ctx,services,console,force)}
                catch(e:CancellationException){throw e}catch(_:Exception){errors++;continue}
            if(!fresh)errors++
            if(catalog.length()==0)continue
            val updates=linkedMapOf<String,Triple<String,String,Int>>()
            var lastUpdate=-1000L
            for((index,g) in list.withIndex()){
                currentCoroutineContext().ensureActive()
                val now=android.os.SystemClock.elapsedRealtime()
                if(now-lastUpdate>=1000 || index==0){lastUpdate=now;status.value="Checking ${Systems.byId(system).shortName} · ${index+1} / ${list.size}"}
                val revised=console!=27 && g.relativePath.substringAfterLast('.').lowercase() in setOf("zip","7z","smd")
                val hash=if(g.raHash.matches(digest) && (!revised || g.raGameId>0))g.raHash else {
                    val key=org.retros.console.emulation.runtime.storageKey("$console/${g.sha256}/${g.relativePath}/${g.size}/${g.modified}") + if(revised)"-v4" else ""
                    val remembered=cache.getString(key,null)
                    if(remembered!=null && (!force || (remembered==g.raHash && remembered.matches(digest))))remembered
                    else try{identify(ctx,g,console).orEmpty().also {cache.edit().putString(key,it).apply()}}catch(e:CancellationException){throw e}catch(_:Exception){fileErrors++;continue}
                }
                val id=catalog.optInt(hash)
                if(id>0)matches++
                if(hash.isNotEmpty() && (g.raHash!=hash || g.raGameId!=id)) {
                    updates[g.id]=Triple(g.sha256,hash,id)
                    identified[g.id]=hash to id
                }
                if(updates.size>=100){repo.applyAchievements(updates);updates.clear()}
            }
            if(updates.isNotEmpty())repo.applyAchievements(updates)
        }
        val wait=if(errors>0 || fileErrors>0)15*60_000L else 86_400_000L
        val summary=buildString {
            append("$matches compatible ROMs")
            if(errors>0)append(" · $errors catalogues unavailable")
            if(fileErrors>0)append(" · $fileErrors files could not be read")
        }
        cache.edit().putLong("scan-stamp-v1",if(identified.isEmpty())stamp else scanStamp(games,identified))
            .putLong("next-scan-v1",System.currentTimeMillis()+wait).putString("scan-summary-v1",summary).apply()
        status.value=summary
    }}
}
