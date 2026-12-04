package org.retros.console.emulation.runtime

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.retros.console.online.readBounded

/** All calls into rc_client, including HTTP completions, run on the emulation owner thread. */
internal class NativeAchievements(private val ctx:Context,private val handle:Long,private val enqueue:(()->Unit)->Unit,
    private val notify:(AchievementNotice)->Unit,private val report:(String)->Unit) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var previous=""
    private var active=false
    private var account=""
    private var pendingStart:(()->Boolean)?=null
    private var memoryAttempts=0
    private var nextMemoryCheck=0L
    fun start(console:Int,hash:String,banks:LongArray?=null){
        if(console<=0 || !hash.matches(Regex("[a-f0-9]{32}")))return
        val login=credentials(ctx) ?: return
        account=login.getString("user").orEmpty();val token=login.getBoolean("isToken");val secret=login.getString("secret").orEmpty()
        previous=secret
        if(account.isBlank() || secret.isBlank()){report("RetroAchievements · add emulator sign-in in Accounts to earn achievements.");return}
        pendingStart={
            if(banks!=null)NativeCore.achievementStartDolphin(console,banks,hash,account,secret,token)
            else NativeCore.achievementStart(handle,console,hash,account,secret,token)
        }
        poll()
    }
    fun poll(){
        if(!active){
            val start=pendingStart ?: return
            val now=SystemClock.elapsedRealtime()
            if(now<nextMemoryCheck)return
            // Some cores, including Mupen64Plus, allocate system RAM on their first emulated frame.
            if(!start()){
                memoryAttempts++
                if(memoryAttempts>=30){
                    pendingStart=null;previous=""
                    report("This core has no readable achievement memory for this game.")
                } else {
                    if(memoryAttempts==1)report("Waiting for the core’s achievement memory…")
                    nextMemoryCheck=now+minOf(1000L,memoryAttempts*100L)
                }
                return
            }
            pendingStart=null
            active=true
        }
        repeat(16){
            val event=NativeCore.achievementPoll(handle) ?: return
            when(event[0]){
                "token"->{
                    val data=android.os.Bundle().apply {putString("user",account);putString("previous",previous);putString("token",event[1])}
                    ctx.contentResolver.call(control,"achievementToken",null,data);previous=""
                }
                "status"->report(event[1])
                "connected","award"->AchievementNotice.from(event)?.let { notice ->
                    report(when(notice) {
                        is AchievementNotice.Connected -> "RetroAchievements connected · ${notice.earned}/${notice.total} earned"
                        is AchievementNotice.Unlock -> "Achievement unlocked · ${notice.title}"
                    })
                    notify(notice)
                }
                "http"->{val id=event[1].toInt()
                    scope.launch {
                        val result=try {
                            val url=event[2].toHttpUrl()
                            require(url.isHttps && url.host=="retroachievements.org" && url.encodedPath=="/dorequest.php")
                            val request=Request.Builder().url(url).header("User-Agent","RetrOS/0.3 (Android) rcheevos/12.5.0")
                            if(event[3].isNotEmpty())request.post(event[3].toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                            client.newCall(request.build()).execute().use {r->r.code to (r.body?.byteStream()?.use {readBounded(it,16*1024*1024)} ?: byteArrayOf())}
                        }catch(e:CancellationException){throw e}catch(_:Exception){-1 to byteArrayOf()}
                        ensureActive();enqueue {NativeCore.achievementAnswer(handle,id,result.first,result.second);poll()}
                    }
                }
            }
        }
    }
    fun frame(){if(active && handle==-1L)NativeCore.achievementDolphinFrame()}
    fun reset(){if(active && handle==-1L)NativeCore.achievementDolphinReset()}
    fun close(){active=false;pendingStart=null;previous="";scope.cancel();if(handle==-1L)NativeCore.achievementDolphinClose()}
    companion object {
        private val control=android.net.Uri.parse("content://org.retros.console.nativecontrol")
        fun credentials(ctx:Context)=ctx.contentResolver.call(control,"achievementCredentials",null,null)
        private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()}
}
