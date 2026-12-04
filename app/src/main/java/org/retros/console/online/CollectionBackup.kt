package org.retros.console.online

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.data.LibraryRepository
import org.retros.console.emulation.runtime.*
import org.retros.console.library.*
import org.retros.console.model.Game
import java.io.*
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.*

/** Portable media and states share game identities with the original artwork backup. */
object CollectionBackup {
    private val lock=Mutex()
    private const val MAX_ITEM=768L*1024*1024
    private const val MAX_TOTAL=32L*1024*1024*1024
    private const val MAX_ENTRIES=80000
    private const val MAX_INDEX=32*1024*1024
    private const val INCOMPLETE="This backup is incomplete or damaged. Finish copying the ZIP or export it again."
    private val dataEntry=Regex("data/(0|[1-9][0-9]{0,5})")
    private data class Identity(val system:String,val path:String,val rom:String,val title:String)
    private fun JSONObject.identity()=Identity(getString("system"),getString("path"),optString("rom"),optString("title"))
    private fun kind(k:String){require(k in setOf("scrapes","states"))}
    private fun hash()=MessageDigest.getInstance("SHA-256")
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it)}
    private suspend fun copy(input:InputStream,out:OutputStream,max:Long,sha:MessageDigest?=null):Long {
        val buf=ByteArray(96*1024);var size=0L
        while(true){currentCoroutineContext().ensureActive();val n=input.read(buf);if(n<0)break
            size+=n;require(size<=max){"Backup exceeds its size limit."};out.write(buf,0,n);sha?.update(buf,0,n)}
        return size
    }

    suspend fun export(ctx:Context,repo:LibraryRepository,type:String,out:OutputStream,progress:(String)->Unit={}):Int=withContext(Dispatchers.IO){lock.withLock {
        kind(type);val rows=JSONArray();var total=0L;val saves=File(ctx.filesDir,"native-saves")
        ZipOutputStream(BufferedOutputStream(out)).use {zip->
            zip.setLevel(1)
            suspend fun add(meta:JSONObject,input:InputStream){
                input.use {require(rows.length()<MAX_ENTRIES);val id="data/"+rows.length();val sha=hash()
                    zip.putNextEntry(ZipEntry(id));val size=copy(it,zip,minOf(MAX_ITEM,MAX_TOTAL-total),sha);zip.closeEntry()
                    total+=size;rows.put(meta.put("entry",id).put("bytes",size).put("sha",hex(sha.digest())))
                }
            }
            for(g in repo.games.value.filter {!it.demo && !it.missing}) {
                currentCoroutineContext().ensureActive()
                fun meta()=JSONObject().put("system",g.systemId).put("path",g.relativePath).put("rom",g.sha256).put("title",g.title)
                if(type=="scrapes"){
                    val files=GameMedia.decode(g.media)
                    if(files.isEmpty() && g.artwork.isBlank())continue
                    progress(g.title)
                    val cover=File(g.artwork)
                    if(cover.isFile && cover.canonicalFile.parentFile==File(ctx.filesDir,"artwork").canonicalFile)
                        add(meta().put("kind","cached-cover").put("credit",g.artworkCredit).put("description",g.description),cover.inputStream())
                    for(f in files){val stream=ctx.contentResolver.openInputStream(Uri.parse(f.uri)) ?: error("Reconnect media for ${g.title}.")
                        add(meta().put("kind",f.kind).put("name",f.name),stream)}
                } else for(state in StateGallery.list(saves,g.id)){
                    progress(g.title)
                    val file=state.file.takeIf { runCatching{StateGallery.header(it)}.isSuccess } ?: File(state.file.path+".previous")
                    val id=rows.length()
                    add(meta().put("kind","state").put("slot",state.slot).put("label",state.title).put("time",state.savedAt),file.inputStream())
                    state.preview?.let {add(meta().put("kind","preview").put("state",id),it.inputStream())}
                }
            }
            val manifest=JSONObject().put("format","RetrOS collection").put("version",1).put("type",type).put("items",rows).toString().toByteArray()
            require(manifest.size<=MAX_INDEX);zip.putNextEntry(ZipEntry("manifest.json"));zip.write(manifest);zip.closeEntry()
        };rows.length()
    }}

    suspend fun restore(ctx:Context,repo:LibraryRepository,type:String,input:InputStream,progress:(String)->Unit={}):String=withContext(Dispatchers.IO){lock.withLock {
        kind(type);val staging=java.nio.file.Files.createTempDirectory(ctx.cacheDir.toPath(),"collection-").toFile()
        val createdCovers=mutableSetOf<File>()
        try {
            val files=mutableMapOf<String,Pair<File,String>>();var manifest:JSONObject?=null;var total=0L
            try { ZipInputStream(BufferedInputStream(input)).use {z->while(true) {
                val en=z.nextEntry ?: break
                if(en.name=="manifest.json"){require(manifest==null);manifest=JSONObject(readBounded(z,MAX_INDEX).toString(Charsets.UTF_8))}
                else {
                    require(dataEntry.matches(en.name) && !files.containsKey(en.name) && files.size<MAX_ENTRIES)
                    val f=File(staging,en.name.substringAfter('/'));val md=hash();f.outputStream().use {total+=copy(z,it,minOf(MAX_TOTAL-total,MAX_ITEM),md)}
                    files[en.name]=f to hex(md.digest())
                    if(files.size%64==0)progress("Checking backup · ${files.size} files")
                };z.closeEntry()
            }} }catch(e:EOFException){throw IllegalArgumentException(INCOMPLETE,e)}
            catch(e:ZipException){throw IllegalArgumentException(INCOMPLETE,e)}
            val index=requireNotNull(manifest){INCOMPLETE}
            require(index.getString("format")=="RetrOS collection" && index.getInt("version")==1 && index.getString("type")==type) {
                if(type=="states")"Choose a RetrOS save-state backup." else "Choose a RetrOS scraped-media backup."
            }
            val items=index.getJSONArray("items").objects();require(items.size==files.size)
            items.forEachIndexed {i,m->val file=files.getValue("data/$i");require(m.getString("entry")=="data/$i" && m.getLong("bytes")==file.first.length() && m.getString("sha")==file.second)}
            repo.refresh()
            val indexByGame=ArtworkBackup.Index(repo.games.value)
            val identities=items.map {it.identity()}
            val sources=identities.distinct()
            val matches=sources.associateWith {source->
                indexByGame.find(source.system,source.path,source.rom,if(type=="scrapes")source.title else "")
            }
            // Across differently packaged games accept artwork only when one source and one local edition agree.
            val titleOwners=if(type=="scrapes")sources.groupBy {it.system to ArtworkMatching.titleKey(it.title)}
                .mapValues {(_,group)->group.map {it.rom.ifBlank {it.path}}.distinct().size} else emptyMap()
            val strongTargets=matches.values.filter {it.rank>1}.flatMap {it.games}.mapTo(mutableSetOf()) {it.id}
            val previews=items.filter {it.optString("kind")=="preview"}.associateBy {it.getInt("state")}
            var applied=0;var kept=0;var unmatched=0
            val updates=mutableMapOf<String,MutableList<MediaFile>>()
            val covers=mutableMapOf<String,Pair<Game,Game>>()
            val covered=mutableSetOf<String>()
            val mediaNames=mutableMapOf<String,MutableSet<Pair<String,String>>>()
            var batchSize=0
            suspend fun commitBatch()=withContext(NonCancellable){
                if(covers.isNotEmpty()) {
                    val count=repo.restoreArtwork(covers.values.toList())
                    applied+=count;kept+=covers.size-count;covers.clear()
                }
                repo.addMedia(updates)
                applied+=updates.values.sumOf {it.size};updates.clear();batchSize=0
            }
            var lastProgress=0L
            for((i,m) in items.withIndex()){
                currentCoroutineContext().ensureActive()
                val role=m.getString("kind");if(role=="preview")continue
                val source=identities[i];val match=matches.getValue(source)
                val targets=if(match.rank==1)match.games.filter {it.id !in strongTargets &&
                    titleOwners[source.system to ArtworkMatching.titleKey(source.title)]==1} else match.games
                if(targets.isEmpty()){unmatched++;continue}
                val now=android.os.SystemClock.elapsedRealtime()
                if(now-lastProgress>=300 || i==0){progress("Restoring ${i+1} / ${items.size} · ${source.title}");lastProgress=now}
                val f=files.getValue("data/$i").first
                for(g in targets) {
                    if(type=="states"){
                        require(role=="state");if(NativeLaunchSessions.activeGame(g.id)){kept++;continue}
                        val h=StateGallery.header(f)
                        require(h.getString("kind")=="state" && h.getInt("schema")==1 && h.getString("content").matches(Regex("[a-f0-9]{64}")))
                        val slot=m.getInt("slot");require(slot in 0 until StateGallery.SLOT_COUNT)
                        val store=SessionStorage(File(ctx.filesDir,"native-saves"),g.id,h.getString("core"),h.getString("version"),h.getString("abi"),h.getString("commit"),h.getString("content"))
                        if(store.stateExists(slot)){kept++;continue}
                        store.import("state",f.readBytes(),slot)
                        val restored=StateGallery.list(File(ctx.filesDir,"native-saves"),g.id).first {it.slot==slot && it.coreId==store.coreId && it.contentHash==store.contentHash && it.version==store.coreVersion && it.commit==store.commit && it.abi==store.abi}
                        val preview=previews[i]?.let {files.getValue(it.getString("entry")).first}?.takeIf {it.length() in 1..1048576}
                        val pic=if(preview==null)"" else "preview-"+h.getString("sha256")+".png"
                        if(preview!=null)SessionStorage.atomic(File(restored.file.parentFile,pic),preview.readBytes())
                        val metadata=JSONObject().put("schema",1).put("sha256",h.getString("sha256")).put("title",m.optString("label").take(80)).put("savedAt",m.optLong("time")).put("preview",pic)
                        SessionStorage.atomic(File(restored.file.path+".json"),metadata.toString().toByteArray());applied++
                    } else if(role=="cached-cover"){
                        if(!covered.add(g.id) || (g.artwork.isNotBlank() && File(g.artwork).isFile)){kept++;continue}
                        val b=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true};android.graphics.BitmapFactory.decodeFile(f.path,b)
                        require(b.outWidth>0 && b.outHeight>0 && b.outWidth.toLong()*b.outHeight<=40_000_000)
                        val dst=File(File(ctx.filesDir,"artwork").apply{mkdirs()},"backup-"+m.getString("sha")+".image")
                        if(!dst.isFile){require(f.length()<=ArtworkBackup.MAX_IMAGE);SessionStorage.atomic(dst,f.readBytes());createdCovers.add(dst)}
                        covers[g.id]=g to g.copy(artwork=dst.path,artworkCredit=m.optString("credit"),description=m.optString("description").ifBlank{g.description})
                        batchSize++
                    } else {
                        val name=m.getString("name");val checked=GameMedia.candidate("",GameMedia.directory(role),name,"") ?: error("Unknown media type.")
                        require(checked.file.kind==role)
                        val sourceStem=m.getString("path").substringAfterLast('/').substringBeforeLast('.')
                        val targetStem=g.relativePath.substringAfterLast('/').substringBeforeLast('.')
                        val portableName=if(name.startsWith(sourceStem,true))targetStem+name.drop(sourceStem.length) else name
                        val names=mediaNames.getOrPut(g.id){GameMedia.decode(g.media).mapTo(mutableSetOf()){it.kind to it.name.lowercase(Locale.ROOT)}}
                        if(!names.add(role to portableName.lowercase(Locale.ROOT))){kept++;continue}
                        val media=GameMedia.publish(ctx,g,role,f,name.substringAfterLast('.'),originalName=portableName)
                        updates.getOrPut(g.id){mutableListOf()}.add(media);batchSize++
                    }
                    if(batchSize>=128)commitBatch()
                }
            }
            if(batchSize>0)commitBatch()
            "$applied restored · $kept already present or in use · $unmatched unmatched"
        }finally{
            if(createdCovers.isNotEmpty()){
                val referenced=repo.games.value.mapTo(mutableSetOf()) {it.artwork}
                createdCovers.filter {it.path !in referenced}.forEach {it.delete()}
            }
            staging.deleteRecursively()
        }
    }}
}
