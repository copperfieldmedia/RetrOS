package org.retros.console.device

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One local, bounded diagnostic. Messages, storage paths, thread names and
 * arguments are excluded because they may contain account or game information. */
object CrashJournal {
    fun install(context: Context) {
        val previous=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler {thread,error ->
            runCatching {
                val target=AtomicFile(File(context.filesDir,"last-crash.json"))
                val bytes=summarize(error).toString().toByteArray()
                val stream=target.startWrite()
                try {stream.write(bytes);target.finishWrite(stream)}catch(e: Exception){target.failWrite(stream)}
            }
            previous?.uncaughtException(thread,error)
        }
    }
    fun summarize(error: Throwable): JSONObject=JSONObject().put("schema",1)
        .put("appVersion",org.retros.console.BuildConfig.VERSION_NAME)
        .put("occurredAt",java.time.Instant.now().toString())
        .put("exceptionType",error.javaClass.name.take(200))
        .put("appFrames",JSONArray().apply {error.stackTrace.filter {it.className.startsWith("org.retros.console.")}.take(20).forEach {frame ->put(JSONObject().put("class",frame.className.take(200)).put("method",frame.methodName.take(100)).put("line",frame.lineNumber))}})
    fun read(context: Context): JSONObject?=runCatching {val file=File(context.filesDir,"last-crash.json");if(file.length() in 1..16384)JSONObject(file.readText()) else null}.getOrNull()
    fun clear(context: Context) {AtomicFile(File(context.filesDir,"last-crash.json")).delete()}
}
