package org.retros.console.emulation.runtime

import org.json.JSONObject
import java.io.File

/** Independent of frontend health; only this session process writes the per-core journal. */
class NativeSessionGuard(root: File,private val core: String,private val now: ()->Long=System::currentTimeMillis) {
    private val file=File(root.apply {check(mkdirs() || isDirectory)},"${storageKey(core)}.json")
    private var failures=0
    fun begin(): Boolean {
        val previous=runCatching {if(file.length() in 1..4096)JSONObject(file.readText()) else JSONObject()}.getOrDefault(JSONObject())
        val recent=now()-previous.optLong("at",0) in 0..120_000
        failures=if(recent)previous.optInt("failures",0).coerceIn(0,2)+(if(previous.optBoolean("active"))1 else 0) else 0
        if(failures>=2){write(false);return false}
        write(true);return true
    }
    fun healthy(){failures=0;write(true)}
    fun running(){write(true)}
    fun complete(){failures=0;write(false)}
    fun retry(){failures=0;write(false)}
    private fun write(active: Boolean)=SessionStorage.atomic(file,JSONObject().put("schema",1).put("core",core).put("active",active).put("failures",failures).put("at",now()).toString().toByteArray())
}
