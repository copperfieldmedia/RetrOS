package org.retros.console.data

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class PlaytimeRecord(val session: String,val game: String,val milliseconds: Long,val estimated: Boolean,val closed: Boolean)

/** Monotonic, active-only timing. Native sessions checkpoint at pause/exit and every 15 seconds.
 * Cumulative records make frontend imports idempotent, including a crash between commit and cleanup. */
class PlaytimeClock(private val now: ()->Long={android.os.SystemClock.elapsedRealtime()}) {
    private var since: Long?=null
    private var accumulated=0L
    fun active(value: Boolean) {val time=now();since?.let {accumulated+=(time-it).coerceAtLeast(0)};since=if(value)time else null}
    fun milliseconds(): Long=accumulated+(since?.let {(now()-it).coerceAtLeast(0)} ?: 0)
}

class PlaytimeJournal(private val root: File,private val game: String,private val estimated: Boolean=false) {
    private val id=UUID.randomUUID().toString()
    private val clock=PlaytimeClock()
    private var finished=false
    @Synchronized fun active(value: Boolean){if(!finished){clock.active(value);checkpoint()}}
    @Synchronized fun elapsed()=clock.milliseconds()
    @Synchronized fun checkpoint(closed: Boolean=false) {
        if(finished)return
        if(closed)clock.active(false)
        root.mkdirs()
        val file=AtomicFile(File(root,"$id.json"))
        val bytes=JSONObject().put("session",id).put("game",game).put("milliseconds",clock.milliseconds())
            .put("estimated",estimated).put("closed",closed).toString().toByteArray()
        val out=file.startWrite()
        try{out.write(bytes);file.finishWrite(out);finished=closed}catch(e: Exception){file.failWrite(out);throw e}
    }
    companion object {
        fun read(root: File): List<Pair<File,PlaytimeRecord>> = root.listFiles().orEmpty()
            .filter {it.name.matches(Regex("[a-f0-9-]{36}\\.json"))}.take(10000).mapNotNull {file->runCatching {
                require(file.length() in 1..4096);val bytes=AtomicFile(file).readFully();require(bytes.size<=4096)
                val j=JSONObject(String(bytes));val id=j.getString("session");val game=j.getString("game");val ms=j.getLong("milliseconds")
                require(file.name=="$id.json" && game.length in 1..1024 && ms in 0..315_576_000_000L)
                file to PlaytimeRecord(id,game,ms,j.optBoolean("estimated"),j.optBoolean("closed"))
            }.getOrNull()}
    }
}

fun playtimeLabel(milliseconds: Long): String {
    val minutes=milliseconds.coerceAtLeast(0)/60000
    return when {milliseconds<=0->"Not tracked yet";minutes==0L->"Less than a minute";minutes<60->"${minutes}m played";else->"${minutes/60}h ${minutes%60}m played"}
}
