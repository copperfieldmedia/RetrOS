package org.retros.console.startup

import android.content.Context

/** Only a short startup window is counted. Normal later process death is not a failed start. */
object StartupGuard {
    private var entered=false
    private var permitted=true
    internal fun mustRecover(attempts: Int,previous: Long,now: Long)=attempts>=2 && now-previous in 0..120_000
    @Synchronized fun begin(context: Context,retry: Boolean=false): Boolean {
        if(entered && !retry)return permitted
        val prefs=context.getSharedPreferences("frontend-startup",Context.MODE_PRIVATE)
        val now=System.currentTimeMillis()
        val previous=prefs.getLong("at",0)
        val attempts=if(retry || now-previous !in 0..120_000)0 else prefs.getInt("attempts",0)
        entered=true;permitted=!mustRecover(attempts,previous,now)
        if(permitted)prefs.edit().putLong("at",now).putInt("attempts",attempts+1).commit()
        return permitted
    }
    fun healthy(context: Context) {context.getSharedPreferences("frontend-startup",Context.MODE_PRIVATE).edit().clear().apply()}
}
