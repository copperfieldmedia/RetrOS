package org.retros.console.online

import android.graphics.BitmapFactory
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.data.LibraryRepository
import org.retros.console.model.Game
import java.io.*
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.*

/** Portable artwork only. Archive names are never used as filesystem paths. */
object ArtworkBackup {
    const val MAX_IMAGE=16*1024*1024
    const val MAX_MANIFEST=16*1024*1024
    const val MAX_TOTAL=2L*1024*1024*1024
    const val MAX_GAMES=10000
    private val hash=Regex("[a-f0-9]{64}")
    data class Entry(val system: String,val relative: String,val content: String,val image: String,val bytes: Long,val credit: String,val description: String,val title: String="")
    data class Result(val restored: Int,val unmatched: Int,val kept: Int,val ambiguous: Int=0)
    private fun sha(file: File): String {val digest=MessageDigest.getInstance("SHA-256");file.inputStream().buffered().use {input->val buffer=ByteArray(65536);while(true){val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}};return digest.digest().joinToString(""){"%02x".format(it)}}
    private fun image(file: File) {
        require(file.length() in 1..MAX_IMAGE.toLong()) {"An artwork image is too large or empty."}
        val options=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,options)
        require(options.outWidth in 1..8192 && options.outHeight in 1..8192 && options.outWidth.toLong()*options.outHeight<=32_000_000 && options.outMimeType in setOf("image/png","image/jpeg","image/webp")) {"The backup contains an unsupported artwork image."}
    }
    suspend fun export(games: List<Game>,artwork: File,output: OutputStream,progress: (String)->Unit): Int=withContext(Dispatchers.IO) {
        val items=games.filter {!it.demo && it.artwork.isNotBlank()};require(items.size<=MAX_GAMES)
        val files=linkedMapOf<String,File>();val entries=JSONArray();var total=0L
        for((index,game) in items.withIndex()) {
            currentCoroutineContext().ensureActive()
            val file=File(game.artwork)
            if(!file.isFile || file.canonicalFile.parentFile!=artwork.canonicalFile)continue
            image(file);val digest=sha(file)
            if(digest !in files){total+=file.length();require(total<=MAX_TOTAL) {"Artwork exceeds the 2 GB archive limit."};files[digest]=file}
            entries.put(JSONObject().put("system",game.systemId).put("relative",game.relativePath.take(2048)).put("content",game.sha256)
                .put("image",digest).put("bytes",file.length()).put("credit",game.artworkCredit.take(2048)).put("description",game.description.take(16000)).put("title",game.title.take(200)))
            progress("Preparing ${index+1} / ${items.size}")
        }
        require(entries.length()>0) {"No downloaded artwork is available to back up."}
        val manifest=JSONObject().put("format","retros-artwork").put("version",1).put("identityVersion",2).put("created",System.currentTimeMillis()).put("games",entries).toString().toByteArray()
        require(manifest.size<=MAX_MANIFEST)
        ZipOutputStream(output.buffered()).use {zip->
            zip.putNextEntry(ZipEntry("manifest.json"));zip.write(manifest);zip.closeEntry()
            for((index,entry) in files.entries.withIndex()) {
                currentCoroutineContext().ensureActive()
                require(entry.value.isFile && sha(entry.value)==entry.key) {"Artwork changed during backup. Please try again."}
                zip.putNextEntry(ZipEntry("images/${entry.key}.image"));entry.value.inputStream().use {it.copyTo(zip)};zip.closeEntry()
                progress("Writing ${index+1} / ${files.size} images")
            }
        }
        entries.length()
    }
    private fun bounded(input: InputStream,max: Int): ByteArray {val out=ByteArrayOutputStream();val b=ByteArray(65536);var count=0;while(true){val n=input.read(b);if(n<0)break;count+=n;require(count<=max){"An archive entry exceeds its size limit."};out.write(b,0,n)};return out.toByteArray()}
    private fun entries(bytes: ByteArray): List<Entry> {
        val j=JSONObject(String(bytes,Charsets.UTF_8));require(j.getString("format")=="retros-artwork" && j.getInt("version") in 1..2) {"Choose a RetrOS artwork backup."}
        val list=j.getJSONArray("games");require(list.length() in 1..MAX_GAMES)
        return List(list.length()){i->val a=list.getJSONObject(i)
            Entry(a.getString("system"),a.getString("relative"),a.getString("content"),a.getString("image"),a.getLong("bytes"),a.optString("credit"),a.optString("description"),a.optString("title")).also {
                require(it.system.matches(Regex("[a-z0-9_-]{1,40}")) && it.relative.length<=2048 && (it.content.isEmpty() || hash.matches(it.content)) && hash.matches(it.image) && it.bytes in 1..MAX_IMAGE.toLong() && it.credit.length<=2048 && it.description.length<=16000 && it.title.length<=200 && it.title.none(Char::isISOControl))
            }
        }
    }
    private fun path(value: String)=value.replace('\\','/').trim('/').lowercase(java.util.Locale.ROOT)
    private fun name(value: String)=path(value).substringAfterLast('/')
    private fun stem(value: String)=name(value).substringBeforeLast('.',name(value))
    internal data class Match(val games: List<Game>,val rank: Int)
    /** Build once: a large backup must not scan the entire device library for every cover. */
    internal class Index(games: List<Game>) {
        private val available=games.filter {!it.demo && !it.missing}
        private val contents=available.filter {it.sha256.isNotBlank()}.groupBy {it.systemId to it.sha256}
        private val paths=available.groupBy {it.systemId to path(it.relativePath)}
        private val names=available.groupBy {it.systemId to name(it.relativePath)}
        private val titles by lazy {
            available.flatMap {game->listOf(ArtworkMatching.titleKey(game.title),ArtworkMatching.titleKey(stem(game.relativePath))).filter(String::isNotBlank).distinct().map {key->(game.systemId to key) to game}}.groupBy({it.first},{it.second})
        }
        fun find(entry: Entry) = find(entry.system,entry.relative,entry.content,entry.title)
        fun find(system: String, relative: String, content: String, title: String = ""): Match {
            if(content.isNotBlank())contents[system to content]?.let {return Match(it,4)}
            fun compatible(game: Game)=content.isBlank() || game.sha256.isBlank() || game.sha256==content
            if(relative.isNotBlank()) {
                paths[system to path(relative)].orEmpty().filter(::compatible).singleOrNull()?.let {return Match(listOf(it),3)}
                names[system to name(relative)].orEmpty().filter(::compatible).singleOrNull()?.let {return Match(listOf(it),2)}
            }
            // A v2 title identifies artwork across ZIP/uncompressed dumps and renamed folders.
            // Never use fuzzy names, another system, or choose between multiple local editions.
            if(title.isNotBlank()) {
                val key=ArtworkMatching.titleKey(title)
                titles[system to key].orEmpty().distinctBy {it.id}.singleOrNull()?.let {return Match(listOf(it),1)}
            }
            return Match(emptyList(),0)
        }
    }
    internal fun matches(entry: Entry,games: List<Game>): List<Game> = Index(games).find(entry).games
    suspend fun restore(input: InputStream,artwork: File,cache: File,repository: LibraryRepository,replace: Boolean,progress: (String)->Unit): Result=withContext(Dispatchers.IO) {
        val staging=File(cache,"artwork-import-${UUID.randomUUID()}").apply {check(mkdirs())}
        val owned=mutableListOf<File>();var committed=false
        try {
            val images=mutableMapOf<String,File>();var manifest=emptyList<Entry>()
            ZipInputStream(input.buffered()).use {zip->
                require(zip.nextEntry?.name=="manifest.json") {"The artwork manifest must be first."}
                manifest=entries(bounded(zip,MAX_MANIFEST));zip.closeEntry()
                val expected=manifest.groupBy {it.image}.mapValues {(_,same)->require(same.map {it.bytes}.distinct().size==1);same.first().bytes}
                require(expected.values.sum()<=MAX_TOTAL)
                while(true) {
                    currentCoroutineContext().ensureActive();val e=zip.nextEntry ?: break
                    val digest=e.name.removePrefix("images/").removeSuffix(".image")
                    require(e.name=="images/$digest.image" && hash.matches(digest) && digest in expected && digest !in images && !e.isDirectory) {"Unexpected or duplicate archive entry."}
                    val file=File(staging,"${images.size}.image")
                    var bytes=0L
                    file.outputStream().use {out->val buffer=ByteArray(65536);while(true){val n=zip.read(buffer);if(n<0)break;bytes+=n;require(bytes<=expected.getValue(digest)){"Artwork size does not match."};out.write(buffer,0,n);currentCoroutineContext().ensureActive()}}
                    require(bytes==expected.getValue(digest) && sha(file)==digest) {"Artwork checksum does not match. No covers were changed."};image(file)
                    images[digest]=file;zip.closeEntry();progress("Verified ${images.size} / ${expected.size} images")
                }
                require(images.keys==expected.keys) {"Artwork backup is incomplete. No covers were changed."}
            }
            repository.refresh();val games=repository.games.value
            val updates=linkedMapOf<String,Pair<Game,Entry>>();var unmatched=0;var kept=0;var ambiguous=0
            val index=Index(games)
            data class Candidate(val game: Game,val entry: Entry,val rank: Int)
            val proposals=linkedMapOf<String,MutableList<Candidate>>()
            for(entry in manifest) {
                currentCoroutineContext().ensureActive();val found=index.find(entry)
                if(found.games.isEmpty()){unmatched++;continue}
                for(game in found.games)proposals.getOrPut(game.id){mutableListOf()}.add(Candidate(game,entry,found.rank))
            }
            for(candidates in proposals.values) {
                val strongest=candidates.filter {it.rank==candidates.maxOf {c->c.rank}}
                if(strongest.map {it.entry.image}.distinct().size>1){ambiguous++;continue}
                val (game,entry)=strongest.first()
                if(!replace && game.artwork.isNotBlank() && File(game.artwork).isFile)kept++ else updates[game.id]=game to entry
            }
            artwork.mkdirs();val destinations=mutableMapOf<String,File>()
            for(digest in updates.values.map {it.second.image}.distinct()) {
                currentCoroutineContext().ensureActive();val dest=File(artwork,"import-${UUID.randomUUID()}.image");owned+=dest
                images.getValue(digest).copyTo(dest);destinations[digest]=dest
            }
            currentCoroutineContext().ensureActive()
            val restored=withContext(NonCancellable) {
                repository.restoreArtwork(updates.values.map {(game,e)->game to game.copy(artwork=destinations.getValue(e.image).path,artworkCredit=e.credit,description=e.description.ifBlank {game.description})}).also {committed=true}
            }
            val referenced=repository.games.value.map {it.artwork}.toSet()
            owned.filter {it.path !in referenced}.forEach {it.delete()}
            Result(restored,unmatched,kept,ambiguous)
        } finally {
            if(!committed)owned.forEach {it.delete()}
            staging.deleteRecursively()
        }
    }
}
