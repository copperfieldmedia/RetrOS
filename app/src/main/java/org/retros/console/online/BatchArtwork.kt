package org.retros.console.online

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.data.LibraryRepository
import org.retros.console.model.Game
import java.io.File
import java.util.UUID

data class ScrapeItem(val id: String,val title: String,val artwork: String,val result: String="")
data class ScrapeBatch(val id: String="",val system: String="",val provider: String="",val replace: Boolean=false,
    val items: List<ScrapeItem> = emptyList(),val status: String="idle",val message: String="",val retryAt: Long=0,val extras:Boolean=false) {
    val done get()=items.count {it.result.isNotBlank()}
    val pending get()=items.size-done
}
interface ScrapeCheckpoint {fun read(): ScrapeBatch?;fun write(batch: ScrapeBatch)}
class FileScrapeCheckpoint(file: File): ScrapeCheckpoint {
    private val atomic=AtomicFile(file)
    override fun read(): ScrapeBatch?=runCatching {
        val json=atomic.openRead().bufferedReader().use {JSONObject(it.readText())}
        val list=json.getJSONArray("items");require(list.length()<=10000)
        ScrapeBatch(json.getString("id"),json.getString("system"),json.getString("provider"),json.optBoolean("replace"),
            List(list.length()) {list.getJSONObject(it).let {item -> ScrapeItem(item.getString("id"),item.getString("title"),item.optString("artwork"),item.optString("result"))}},
            json.getString("status").let {if(it=="running") "paused" else it},"Saved queue ready to resume.",json.optLong("retryAt"),json.optBoolean("extras"))
    }.getOrNull()
    override fun write(batch: ScrapeBatch) {
        val json=JSONObject().put("id",batch.id).put("system",batch.system).put("provider",batch.provider).put("replace",batch.replace).put("extras",batch.extras)
            .put("status",batch.status).put("retryAt",batch.retryAt).put("items",JSONArray().apply {batch.items.forEach {put(JSONObject().put("id",it.id).put("title",it.title).put("artwork",it.artwork).put("result",it.result))}})
        val out=atomic.startWrite()
        try {out.write(json.toString().toByteArray());atomic.finishWrite(out)} catch(e: Exception) {atomic.failWrite(out);throw e}
    }
}
interface ScrapeBackend {
    suspend fun check(provider: String)
    suspend fun game(id: String): Game?
    suspend fun search(provider: String,title: String,system: String): List<ArtworkCandidate>
    suspend fun apply(game: Game,candidate: ArtworkCandidate,batch: String): Boolean
    suspend fun supplement(game:Game,candidate:ArtworkCandidate):Boolean=false
    fun alreadyApplied(game: Game,batch: String): Boolean
}
class LibraryScrapeBackend(private val context: Context,private val library: LibraryRepository,private val services: OnlineServices,private val web: WebTransport): ScrapeBackend {
    override suspend fun check(provider: String) {services.checkArtworkCredentials(provider);library.refresh()}
    override suspend fun game(id: String)=library.games.value.find {it.id==id}
    override suspend fun search(provider: String,title: String,system: String)=services.search(provider,title,system)
    private fun directory()=File(context.filesDir,"artwork").apply {mkdirs()}
    override fun alreadyApplied(game: Game,batch: String)=File(game.artwork).let {it.parentFile==directory() && it.name.startsWith("batch-$batch-") && it.isFile}
    override suspend fun supplement(game:Game,candidate:ArtworkCandidate):Boolean {
        val items=MediaScrapes.store(context,game,candidate,null,services,web)
        if(items.isNotEmpty())library.update(game.id){it.copy(media=org.retros.console.library.GameMedia.encode(org.retros.console.library.GameMedia.decode(it.media)+items))}
        return items.isNotEmpty()
    }
    override suspend fun apply(game: Game,candidate: ArtworkCandidate,batch: String): Boolean {
        val file=File(directory(),"batch-$batch-${UUID.randomUUID()}.image")
        var adopted=false
        try {
            web.artwork(candidate.imageUrl,file)
            val media=MediaScrapes.store(context,game,candidate,file,services,web)
            currentCoroutineContext().ensureActive()
            // Adoption and the local ownership flag must complete together when cancelled.
            withContext(NonCancellable) {
                library.adoptArtwork(game,file.absolutePath,candidate.credit,candidate.description) {adopted=true}
                if(adopted && game.artwork.isNotBlank()) File(game.artwork).takeIf {it.parentFile==directory()}?.delete()
            }
            if(adopted && media.isNotEmpty()) library.update(game.id){it.copy(media=org.retros.console.library.GameMedia.encode(org.retros.console.library.GameMedia.decode(it.media)+media))}
            return adopted
        } finally {if(!adopted)file.delete()}
    }
}

/** One sequential, checkpointed queue. No response JSON, URLs or credentials are persisted. */
class BatchArtwork(private val backend: ScrapeBackend,private val checkpoint: ScrapeCheckpoint,private val now: ()->Long=System::currentTimeMillis) {
    private val state=MutableStateFlow(checkpoint.read() ?: ScrapeBatch())
    val progress=state.asStateFlow()
    @Volatile private var job: Job?=null
    @Synchronized fun prepare(games: List<Game>,system: String,provider: String,replace: Boolean,extras:Boolean=false) {
        require(job==null || job?.isCompleted==true) {"Wait for the current scrape to finish pausing."}
        require(provider in setOf("screenscraper","thegamesdb","steamgriddb"))
        val items=games.filter {it.systemId==system && !it.demo && !it.missing && (extras || replace || it.artwork.isBlank())}.sortedBy {it.title.lowercase()}
        require(items.isNotEmpty()) {"No eligible games in this system."};require(items.size<=10000) {"A batch supports up to 10,000 games."}
        save(ScrapeBatch(UUID.randomUUID().toString(),system,provider,replace,items.map {ScrapeItem(it.id,it.title,it.artwork)},"paused","Ready to scrape.",extras=extras))
    }
    private fun save(value: ScrapeBatch) {checkpoint.write(value);state.value=value}
    @Synchronized fun start(scope: CoroutineScope): Job {
        job?.takeIf {!it.isCompleted}?.let {return it}
        val launched=scope.launch(start=CoroutineStart.LAZY) {runQueue()}
        job=launched;launched.start();return launched
    }
    suspend fun pause() {job?.cancelAndJoin()}
    private suspend fun match(game: Game,provider: String): ArtworkMatching.Match {
        val candidates=linkedMapOf<Pair<String,String>,ArtworkCandidate>()
        var result: ArtworkMatching.Match=ArtworkMatching.Match.NoMatch
        for(query in ArtworkMatching.queries(game)) {
            currentCoroutineContext().ensureActive()
            for(candidate in backend.search(provider,query,game.systemId)) {
                val key=candidate.provider to candidate.id
                // A later query may include the missing cover or an official alternate name.
                val old=candidates[key]
                candidates[key]=if(old==null)candidate else candidate.copy(imageUrl=candidate.imageUrl.ifBlank {old.imageUrl},alternateTitles=candidate.alternateTitles+old.alternateTitles)
            }
            result=ArtworkMatching.choose(game,candidates.values.toList())
            if(result is ArtworkMatching.Match.Selected || result is ArtworkMatching.Match.Review)break
        }
        return result
    }
    private suspend fun runQueue() {
        if(state.value.pending==0 || state.value.retryAt>now())return
        try {
            save(state.value.copy(status="running",message="Checking account…"))
            backend.check(state.value.provider)
            for(index in state.value.items.indices) {
                currentCoroutineContext().ensureActive()
                val batch=state.value;val item=batch.items[index];if(item.result.isNotBlank())continue
                state.value=batch.copy(message=item.title,retryAt=0)
                val game=backend.game(item.id)
                val result=when {
                    game==null || game.missing || game.demo || game.systemId!=batch.system || game.title!=item.title -> "Skipped: library changed"
                    backend.alreadyApplied(game,batch.id) -> "Applied"
                    game.artwork!=item.artwork || (!batch.replace && !batch.extras && game.artwork.isNotBlank()) -> "Skipped: artwork changed"
                    else -> when(val match=match(game,batch.provider)) {
                        is ArtworkMatching.Match.Selected -> if(batch.extras && !batch.replace && game.artwork.isNotBlank()){if(backend.supplement(game,match.candidate)) "Media saved" else "No new media"} else if(backend.apply(game,match.candidate,batch.id)) "Applied" else "Skipped: library changed"
                        is ArtworkMatching.Match.Review -> "Review: ${match.reason}"
                        ArtworkMatching.Match.NoMatch -> "No match"
                        ArtworkMatching.Match.NoCover -> "No cover"
                    }
                }
                save(state.value.copy(items=state.value.items.toMutableList().also {it[index]=item.copy(result=result)}))
            }
            save(state.value.copy(status="complete",message="Batch complete."))
        } catch(e: CancellationException) {throw e}
        catch(e: Exception) {
            val retry=if(e is ServiceException && e.reason==ServiceFailure.RATE_LIMIT) maxOf(e.retryAt,now()+60_000) else 0
            val reason=when((e as? ServiceException)?.reason) {
                ServiceFailure.AUTH -> "Check this provider in Accounts, then resume."
                ServiceFailure.RATE_LIMIT -> "Provider allowance reached. Wait for the retry time, then resume."
                ServiceFailure.NETWORK -> "Connection interrupted. Resume when online."
                else -> "Scrape paused. Check provider access and storage, then resume."
            }
            runCatching {save(state.value.copy(status="paused",message=reason,retryAt=retry))}.onFailure {state.value=state.value.copy(status="paused",message="Could not save progress. Check free storage.")}
        } finally {
            if(state.value.status=="running")runCatching {save(state.value.copy(status="paused",message="Paused. Progress saved."))}.onFailure {state.value=state.value.copy(status="paused",message="Could not save progress. Check free storage.")}
        }
    }
}
