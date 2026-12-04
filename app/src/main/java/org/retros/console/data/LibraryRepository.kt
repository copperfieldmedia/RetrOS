package org.retros.console.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.retros.console.model.*

class LibraryRepository(private val db: RetrosDatabase) {
    private val state = MutableStateFlow<List<Game>>(emptyList())
    val games = state.asStateFlow()
    private val mutex = Mutex()
    suspend fun refresh() = withContext(Dispatchers.IO) { mutex.withLock { reload() } }
    private fun reload() { state.value = db.games().all().map { it.toGame() } }
    suspend fun update(id: String, change: (Game) -> Game) = withContext(Dispatchers.IO) { mutex.withLock {
        db.games().all().find { it.id == id }?.let { db.games().save(change(it.toGame()).toRow()); reload() }
    } }
    /** Merge launch history into the latest row, without replacing edits made during dispatch. */
    suspend fun recordPlayed(expected: Game, dispatchedProviderId: String?=null, playedAt: Long=System.currentTimeMillis()) = update(expected.id) { current ->
        val pin = dispatchedProviderId?.takeIf {
            it.isNotBlank() && !current.demo && current.providerId.isBlank() && expected.providerId.isBlank() &&
                current.systemId == expected.systemId
        }
        current.copy(lastPlayed=maxOf(current.lastPlayed,playedAt),providerId=pin ?: current.providerId,
            playCount=if(current.demo)current.playCount else (current.playCount.toLong()+1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }
    suspend fun collectPlaytime(root: java.io.File)=withContext(Dispatchers.IO) {mutex.withLock {
        val records=PlaytimeJournal.read(root)
        if(records.isEmpty()){reload();return@withLock}
        db.runInTransaction {
            val rows=db.games().all().associateBy {it.id}
            for((_,record) in records) {
                val row=rows[record.game] ?: continue
                val previous=db.games().sessionTime(record.session) ?: 0L
                val delta=(record.milliseconds-previous).coerceAtLeast(0)
                if(delta>0) {
                    row.playedMillis=(row.playedMillis.coerceAtLeast(0)+delta).coerceAtMost(315_576_000_000L)
                    row.estimatedPlaytime=row.estimatedPlaytime || record.estimated
                    db.games().save(row)
                }
                db.games().saveSession(PlaySessionRow().also {it.id=record.session;it.milliseconds=maxOf(previous,record.milliseconds)})
            }
        }
        // Closed records are immutable. Leave active records for the next cumulative checkpoint.
        records.filter {it.second.closed}.forEach {(file,_)->file.delete()}
        reload()
    }}
    /** Called with cancellation masked by the file owner, so a committed cover is never deleted. */
    suspend fun adoptArtwork(expected: Game,path: String,credit: String,description: String,committed: ()->Unit) = withContext(Dispatchers.IO) {mutex.withLock {
        val current=db.games().all().find {it.id==expected.id}?.toGame() ?: return@withLock
        if(current.title!=expected.title || current.systemId!=expected.systemId || current.artwork!=expected.artwork || current.missing || current.demo)return@withLock
        db.games().save(current.copy(artwork=path,artworkCredit=credit,description=description.ifBlank {current.description}).toRow())
        committed()
        reload()
    }}
    suspend fun demo(enabled: Boolean) = withContext(Dispatchers.IO) { mutex.withLock {
        if (enabled) { if (db.games().all().none { it.demo }) db.games().saveAll(DemoLibrary.games.map { it.toRow() }) }
        else db.games().removeDemo()
        reload()
    } }
    suspend fun restoreArtwork(changes: List<Pair<Game,Game>>): Int=withContext(Dispatchers.IO) {mutex.withLock {
        val current=db.games().all().associateBy {it.id};var count=0
        db.runInTransaction {for((expected,replacement) in changes) {
            val row=current[expected.id]?.toGame() ?: continue
            if(row.artwork!=expected.artwork || row.systemId!=expected.systemId || row.title!=expected.title)continue
            db.games().save(row.copy(artwork=replacement.artwork,artworkCredit=replacement.artworkCredit,description=replacement.description).toRow());count++
        }}
        reload();count
    }}
    suspend fun removeRoot(root: String) = withContext(Dispatchers.IO) { mutex.withLock { db.games().removeRoot(root); reload() } }
    suspend fun sourceUnavailable(root: String) = withContext(Dispatchers.IO) {mutex.withLock {
        db.games().saveAll(db.games().all().filter {it.root==root && !it.missing}.map {it.toGame().copy(missing=true).toRow()});reload()
    }}
    suspend fun regrantRoot(old: String,new: String)=withContext(Dispatchers.IO) {mutex.withLock {
        val grant=android.net.Uri.parse(new)
        val rows=db.games().all().filter {it.root==old}.map {row ->row.toGame().let {game ->
            val document=android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(game.uri))
            game.copy(root=new,uri=android.provider.DocumentsContract.buildDocumentUriUsingTree(grant,document).toString()).toRow()
        }}
        db.runInTransaction {db.games().saveAll(rows)};reload()
    }}
    suspend fun applyAchievements(values:Map<String,Triple<String,String,Int>>) = withContext(Dispatchers.IO){mutex.withLock {
        val rows=db.games().all().mapNotNull {row->values[row.id]?.takeIf {it.first==row.sha256 && !row.missing}?.let {(_,hash,id)->row.apply {raGameId=id;raHash=hash}}}
        if(rows.isNotEmpty()){db.runInTransaction {db.games().saveAll(rows)};reload()}
    }}
    suspend fun addMedia(updates:Map<String,List<org.retros.console.library.MediaFile>>) = withContext(Dispatchers.IO){mutex.withLock {
        if(updates.isNotEmpty()){val rows=db.games().all().mapNotNull {row->updates[row.id]?.let { new->row.apply {media=org.retros.console.library.GameMedia.encode(org.retros.console.library.GameMedia.decode(media)+new)} }}
            db.runInTransaction {db.games().saveAll(rows)};reload()}
    }}
    suspend fun removeEntry(id: String)=withContext(Dispatchers.IO) {mutex.withLock {db.games().remove(id);reload()}}
    suspend fun importEntry(game: Game)=importEntries(listOf(game))
    suspend fun importEntries(games: List<Game>)=withContext(Dispatchers.IO) {mutex.withLock {
        val existing=db.games().all().associateBy {it.id}
        val rows=games.distinctBy {it.id}.map {game -> (existing[game.id]?.toGame()?.copy(missing=false) ?: game).toRow()}
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        db.runInTransaction {db.games().saveAll(rows)}
        reload()
    }}
    suspend fun commitScan(root: String, scanned: List<Game>) = withContext(Dispatchers.IO) { mutex.withLock {
        val old = db.games().all().map { it.toGame() }.filter { it.root == root }
        val byUri = old.associateBy { it.uri }
        val seen = scanned.map { it.uri }.toSet()
        val renameCandidates = old.filter { it.uri !in seen }.groupBy { it.sha256 }
        val usedIds = mutableSetOf<String>()
        val merged = scanned.map { new ->
            val previous = byUri[new.uri] ?: renameCandidates[new.sha256]?.singleOrNull()?.takeIf { new.sha256.isNotEmpty() && it.id !in usedIds }
            if (previous == null) new else {
                usedIds += previous.id
                val changedSystem = !previous.systemOverride && previous.systemId != new.systemId
                val identifiedCps2 = new.dingooCps2 && previous.contentFormat != "cp2"
                val changedIdentification = changedSystem || previous.sha256 != new.sha256 || identifiedCps2
                new.copy(
                    id = previous.id, title = if (previous.titleOverride) previous.title else new.title,
                    favourite = previous.favourite, added = previous.added, lastPlayed = previous.lastPlayed,
                    playedMillis = previous.playedMillis, playCount = previous.playCount, estimatedPlaytime = previous.estimatedPlaytime,
                    artwork = previous.artwork, artworkCredit = previous.artworkCredit, description = previous.description,
                    providerId = if (changedSystem || (identifiedCps2 && previous.providerId != "native:cps2")) "" else previous.providerId,
                    raHash = if (changedIdentification) new.raHash else new.raHash.ifBlank { previous.raHash },
                    raGameId = if (changedIdentification) 0 else previous.raGameId,
                    systemId = if (previous.systemOverride) previous.systemId else new.systemId,
                    systemOverride = previous.systemOverride, titleOverride = previous.titleOverride)
            }
        }
        val retained = merged.map { it.id }.toSet()
        val excluded=old.filter {g -> g.relativePath.split('/').dropLast(1).any(org.retros.console.library.SystemFolders::excluded)}.map {it.id}.toSet()
        db.runInTransaction {
            excluded.forEach {db.games().remove(it)}
            val byId=old.associateBy {it.id}
            val changed=(old.filter { it.id !in retained && it.id !in excluded && !it.missing }.map { it.copy(missing = true) } + merged).filter {byId[it.id]!=it}
            if(changed.isNotEmpty())db.games().saveAll(changed.map {it.toRow()})
        }
        reload()
    } }
}
fun GameRow.toGame() = Game(id,title,systemId,uri,root,relativePath,size,modified,sha256,favourite,missing,added,lastPlayed,artwork,artworkCredit,description,providerId,raGameId,demo,systemOverride,titleOverride,playedMillis,playCount,estimatedPlaytime,media,raHash,contentFormat)
fun Game.toRow() = GameRow().also {
    it.id=id; it.title=title; it.systemId=systemId; it.uri=uri; it.root=root; it.relativePath=relativePath; it.size=size; it.modified=modified; it.sha256=sha256; it.favourite=favourite; it.missing=missing; it.added=added; it.lastPlayed=lastPlayed; it.artwork=artwork; it.artworkCredit=artworkCredit; it.description=description; it.providerId=providerId; it.raGameId=raGameId; it.demo=demo
    it.systemOverride=systemOverride; it.titleOverride=titleOverride;it.playedMillis=playedMillis;it.playCount=playCount;it.estimatedPlaytime=estimatedPlaytime;it.media=media;it.raHash=raHash;it.contentFormat=contentFormat
}
