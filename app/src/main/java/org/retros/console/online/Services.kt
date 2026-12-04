package org.retros.console.online

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.data.CredentialVault
import org.retros.console.data.CredentialReader
import org.retros.console.model.Systems
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ServiceFailure { OTHER, AUTH, RATE_LIMIT, NETWORK, NOT_FOUND }
class ServiceException(message: String, val reason: ServiceFailure=ServiceFailure.OTHER, val retryAt: Long=0): Exception(message)
fun readBounded(input: java.io.InputStream,limit: Int): ByteArray {
    val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
    while(true) { val n=input.read(buffer); if(n<0) break; if(out.size()+n>limit) throw ServiceException("Content exceeds the safe size limit."); out.write(buffer,0,n) }
    return out.toByteArray()
}
fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
interface ApiTransport { suspend fun get(url: String,headers: Map<String,String> = emptyMap(),ttlSeconds: Long=0): String }
class WebTransport(context: Context,private val client: Call.Factory=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS).callTimeout(35,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()): ApiTransport {
    private data class Cached(val text: String,val time: Long)
    // Provider JSON can contain credential-bearing media/pagination URLs. Keep it
    // in bounded memory, never in a plaintext disk/HTTP cache.
    private val responses=java.util.concurrent.ConcurrentHashMap<String,Cached>()
    private val mutex=Mutex()
    private var nextAllowed=0L
    private data class Payload(val code: Int,val headers: Headers,val bytes: ByteArray,val type: String)
    private suspend fun fetch(request: Request,limit: Int): Payload = suspendCancellableCoroutine { continuation ->
        val call=client.newCall(request)
        continuation.invokeOnCancellation {call.cancel()}
        call.enqueue(object: Callback {
            override fun onFailure(call: Call,e: java.io.IOException) {if(continuation.isActive) continuation.resumeWithException(ServiceException("Could not reach the service. Check your connection and try again.",ServiceFailure.NETWORK))}
            override fun onResponse(call: Call,response: Response) {
                try { response.use {
                    val body=it.body ?: throw ServiceException("The service returned an empty response.")
                    if(body.contentLength()>limit) throw ServiceException("Content exceeds the safe size limit.")
                    val bytes=if(it.isSuccessful) readBounded(body.byteStream(),limit) else byteArrayOf()
                    if(continuation.isActive) continuation.resume(Payload(it.code,it.headers,bytes,body.contentType()?.toString().orEmpty()))
                } } catch(e: Exception) {if(continuation.isActive) continuation.resumeWithException(if(e is ServiceException) e else ServiceException("The response could not be read. Please retry."))}
            }
        })
    }
    override suspend fun get(url: String,headers: Map<String,String>,ttlSeconds: Long): String = withContext(Dispatchers.IO) {
        val parsed=url.toHttpUrl()
        require(parsed.isHttps && parsed.host in setOf("www.steamgriddb.com","api.screenscraper.fr","api.thegamesdb.net","retroachievements.org","api.steampowered.com")) { "Untrusted service endpoint." }
        val key=MessageDigest.getInstance("SHA-256").digest((url+headers.toSortedMap().toString()).toByteArray()).joinToString("") { "%02x".format(it) }
        responses[key]?.let { if(ttlSeconds>0 && System.currentTimeMillis()-it.time<ttlSeconds*1000) return@withContext it.text }
        mutex.withLock {
            val wait=nextAllowed-System.currentTimeMillis()
            if(wait>60000) throw ServiceException("Service rate limit reached. Try again later.",ServiceFailure.RATE_LIMIT,nextAllowed)
            if(wait>0) delay(wait)
            currentCoroutineContext().ensureActive()
            nextAllowed=System.currentTimeMillis()+1100
            val request=Request.Builder().url(parsed).header("User-Agent","RetrOS/0.3 (Android) rcheevos/12.5.0").apply { headers.forEach { (k,v)->header(k,v) } }.build()
            val catalogue=parsed.host=="retroachievements.org" && parsed.queryParameter("r")=="systemgames"
            val response=fetch(request,(if(catalogue)32 else 8)*1024*1024)
            response.let {
                when(it.code) {
                    401 -> if(parsed.host=="api.screenscraper.fr") throw ServiceException("ScreenScraper API is currently unavailable for this account (HTTP 401). Try again later or check your account status.") else throw ServiceException("Authentication failed. Check your account credentials and API access.",ServiceFailure.AUTH)
                    403 -> if(parsed.host=="api.screenscraper.fr") throw ServiceException("ScreenScraper rejected the app developer credentials (HTTP 403). Check Dev Pseudo and Password on your developer page; do not use DebugPassword.",ServiceFailure.AUTH) else throw ServiceException("Authentication failed. Check your account credentials and API access.",ServiceFailure.AUTH)
                    429 -> { nextAllowed=System.currentTimeMillis()+(it.headers["Retry-After"]?.toLongOrNull()?.coerceIn(1,3600) ?: 60)*1000; throw ServiceException("Provider rate limit reached. Wait before retrying.",ServiceFailure.RATE_LIMIT,nextAllowed) }
                    404 -> throw ServiceException("No matching resource was found.",ServiceFailure.NOT_FOUND)
                }
                if(it.code !in 200..299) throw ServiceException("The service returned HTTP ${it.code}. Try again later.")
                val bytes=it.bytes
                currentCoroutineContext().ensureActive()
                val text=bytes.toString(Charsets.UTF_8)
                if(!text.trimStart().let { s -> s.startsWith('{') || s.startsWith('[') }) throw ServiceException("The provider returned an unexpected response. Check API access and availability.")
                if(ttlSeconds>0) {
                    while(responses.size>=32 || responses.values.sumOf { it.text.length.toLong() } + text.length > 12*1024*1024) { val oldest=responses.minByOrNull { it.value.time }?.key ?: break; responses.remove(oldest) }
                    responses[key]=Cached(text,System.currentTimeMillis())
                }
                text
            }
        }
    }
    suspend fun artwork(url: String,target: File) = withContext(Dispatchers.IO) { mutex.withLock {
        val wait=nextAllowed-System.currentTimeMillis()
        if(wait>60000) throw ServiceException("Provider rate limit reached. Try again later.",ServiceFailure.RATE_LIMIT,nextAllowed)
        if(wait>0) delay(wait)
        nextAllowed=System.currentTimeMillis()+1100
        val parsed=url.toHttpUrl()
        val allowed=listOf("screenscraper.fr","steamgriddb.com","thegamesdb.net","retroachievements.org")
        require(parsed.isHttps && allowed.any { parsed.host == it || parsed.host.endsWith(".$it") }) { "Untrusted artwork host." }
        val response=fetch(Request.Builder().url(parsed).build(),12*1024*1024)
        response.let {
            if(it.code==429) {nextAllowed=System.currentTimeMillis()+(it.headers["Retry-After"]?.toLongOrNull()?.coerceIn(1,3600) ?: 60)*1000;throw ServiceException("Provider rate limit reached. Wait before retrying.",ServiceFailure.RATE_LIMIT,nextAllowed)}
            if(it.code in setOf(401,403)) throw ServiceException("Artwork access was denied. Check your provider account.",ServiceFailure.AUTH)
            if(it.code !in 200..299) throw ServiceException("Artwork download failed (HTTP ${it.code}).")
            val type=it.type
            if(!type.startsWith("image/") || type.contains("svg")) throw ServiceException("Unsupported artwork format.")
            val bytes=it.bytes
            val bounds=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
            if(bounds.outWidth !in 1..16000 || bounds.outHeight !in 1..16000 || bounds.outWidth.toLong()*bounds.outHeight>40_000_000) throw ServiceException("Artwork dimensions exceed the supported limit.")
            currentCoroutineContext().ensureActive()
            val atomic=android.util.AtomicFile(target)
            val output=atomic.startWrite()
            try {output.write(bytes);atomic.finishWrite(output)} catch(e: Exception) {atomic.failWrite(output);throw e}
        }
    } }
    suspend fun downloadMedia(url:String, kind:String, target:File):String=withContext(Dispatchers.IO) { mutex.withLock {
        val parsed=url.toHttpUrl()
        require(parsed.isHttps && (parsed.host=="screenscraper.fr" || parsed.host.endsWith(".screenscraper.fr")))
        val wait=nextAllowed-System.currentTimeMillis();if(wait>60000)throw ServiceException("Provider allowance reached.",ServiceFailure.RATE_LIMIT,nextAllowed)
        if(wait>0)delay(wait);nextAllowed=System.currentTimeMillis()+1100
        var address=parsed
        var redirects=0
        fun request():Response {
            val call=client.newCall(Request.Builder().url(address).build())
            call.timeout().timeout(3,TimeUnit.MINUTES)
            return call.execute()
        }
        var download=request()
        while(download.isRedirect){
            val next=download.use {it.header("Location")?.let(address::resolve)}
            require(next!=null && next.isHttps && (next.host=="screenscraper.fr" || next.host.endsWith(".screenscraper.fr")) && ++redirects<=4) {"Invalid media redirect."}
            address=next;download=request()
        }
        download.use { response->
            if(response.code==429)throw ServiceException("ScreenScraper allowance reached.",ServiceFailure.RATE_LIMIT,System.currentTimeMillis()+60000)
            if(!response.isSuccessful)throw ServiceException("Media request failed (HTTP ${response.code}).")
            val body=requireNotNull(response.body);val limit=if(kind=="video")512L*1024*1024 else 256L*1024*1024
            require(body.contentLength()<=limit)
            body.byteStream().use {input->target.outputStream().use {out->val buffer=ByteArray(65536);var length=0L;while(true){
                currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;length+=n;require(length<=limit);out.write(buffer,0,n)
            }}}
            val head=ByteArray(16);val n=target.inputStream().use {it.read(head)};require(n>=8)
            when(kind) {
                "manual"->{require(String(head,0,5,Charsets.US_ASCII)=="%PDF-");"pdf"}
                "video"->{require(String(head,4,4,Charsets.US_ASCII)=="ftyp" || head.take(4)==listOf<Byte>(26,69,-33,-93));if(head[0]==26.toByte())"webm" else "mp4"}
                else->{val b=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true};android.graphics.BitmapFactory.decodeFile(target.path,b)
                    require(b.outWidth>0 && b.outHeight>0 && b.outWidth.toLong()*b.outHeight<=40_000_000);when(b.outMimeType){"image/jpeg"->"jpg";"image/webp"->"webp";"image/png"->"png";else->error("Unsupported image")}}
            }
        }
    }}
    fun clearCache() { responses.clear() }
}
data class AccountField(val key: String,val label: String,val secret: Boolean=true)
data class AccountProvider(val id: String,val name: String,val detail: String,val url: String,val fields: List<AccountField>)
object Accounts {
    val all=listOf(
        AccountProvider("ra","RetroAchievements","Library matching, account progress and native softcore achievements.","https://retroachievements.org/controlpanel.php",listOf(AccountField("username","Username",false),AccountField("key","Web API key"),AccountField("password","Emulator sign-in password (optional)"))),
        AccountProvider("screenscraper","ScreenScraper","This development build needs developer access approved for Android RetrOS, plus your normal ScreenScraper login. Request app access on their WebAPI forum; after approval, sign out and back in to see the developer-area link under your username.","https://www.screenscraper.fr/webapi2.php",listOf(AccountField("devid","App developer ID",false),AccountField("devpassword","App developer password"),AccountField("username","ScreenScraper username",false),AccountField("password","ScreenScraper password"))),
        AccountProvider("steamgriddb","SteamGridDB","Community covers, heroes and logos. Use a personal API token from your account preferences.","https://www.steamgriddb.com/profile/preferences/api",listOf(AccountField("key","API key"))),
        AccountProvider("thegamesdb","TheGamesDB","Game metadata and front covers. Requires a registered API key with available allowance.","https://api.thegamesdb.net/",listOf(AccountField("key","API key"))),
        AccountProvider("steam","Steam library","Optional library metadata through Valve's Web API. Steam passwords and download authentication stay in the Steam client or external runtime.","https://steamcommunity.com/dev/apikey",listOf(AccountField("steamid","SteamID64",false),AccountField("key","Personal Web API key")))
    )
}
data class ArtworkCandidate(val id: String,val title: String,val provider: String,val imageUrl: String="",val description: String="",val credit: String="",val system: String="",val systemId: String="",val alternateTitles: Set<String> = emptySet())
data class Achievement(val id: Int,val title: String,val description: String,val points: Int,val earned: Boolean,val hardcore: Boolean,val badge:String="")
data class AchievementProgress(val gameId: Int,val gameTitle: String,val earned: Int,val total: Int,val achievements: List<Achievement>,val fetchedAt: Long=System.currentTimeMillis())
data class RaProfile(val username: String,val points: Int,val rank: String,val recent: List<RaRecentGame>,val softcorePoints: Int=0,val fetchedAt: Long=System.currentTimeMillis(),val recentAwards:List<RaUnlock> = emptyList(),val mediaVersion:Int=2)
class OnlineServices(private val http: ApiTransport,private val vault: CredentialReader) {
    private fun credential(provider: String,key: String): String = vault.read("$provider.$key").ifBlank { throw ServiceException("Connect ${Accounts.all.first { it.id == provider }.name} in Accounts first.",ServiceFailure.AUTH) }
    fun checkArtworkCredentials(provider: String) {
        require(provider in setOf("screenscraper","thegamesdb","steamgriddb")) { "Choose an artwork provider." }
        if(provider=="screenscraper") { credential(provider,"devid");credential(provider,"devpassword") } else credential(provider,"key")
    }
    fun configuredArtworkProviders()=listOf("thegamesdb","screenscraper","steamgriddb").filter {runCatching {checkArtworkCredentials(it)}.isSuccess}
    private fun url(base: String,params: Map<String,String>)=base.toHttpUrl().newBuilder().apply { params.forEach { (k,v)->addQueryParameter(k,v) } }.build().toString()
    private fun ssParams()=mapOf("devid" to credential("screenscraper","devid"),"devpassword" to credential("screenscraper","devpassword"),"softname" to "AndroidRetrOS","output" to "json","ssid" to vault.read("screenscraper.username"),"sspassword" to vault.read("screenscraper.password"))
    suspend fun test(provider: String): String {
        when(provider) {
            "ra" -> { val p=profile(true); return "Connected as ${p.username} · ${p.points} hardcore points" }
            "steam" -> return "Steam library accessible · ${steamLibrary().size} games"
            "screenscraper" -> { val j=JSONObject(http.get(url("https://api.screenscraper.fr/api2/ssuserInfos.php",ssParams()))); val user=j.optJSONObject("response")?.optJSONObject("ssuser") ?: throw ServiceException("ScreenScraper did not confirm API access.");val expected=vault.read("screenscraper.username");if(expected.isNotBlank() && !user.optString("id").equals(expected,true))throw ServiceException("ScreenScraper did not confirm this user login. Check username and password.");if(user.optInt("maxrequestsperday",-1)==0)throw ServiceException("ScreenScraper reports no request allowance for this account.") }
            "steamgriddb" -> { JSONObject(http.get("https://www.steamgriddb.com/api/v2/search/autocomplete/Sonic",mapOf("Authorization" to "Bearer ${credential(provider,"key")}"))).let { if(!it.optBoolean("success")) throw ServiceException("SteamGridDB rejected the request.") } }
            "thegamesdb" -> { JSONObject(http.get(url("https://api.thegamesdb.net/v1/Platforms",mapOf("apikey" to credential(provider,"key"))))).let { if(it.optInt("code") != 200) throw ServiceException("TheGamesDB rejected the request.") } }
        }
        return "Connection verified"
    }
    suspend fun steamLibrary(): List<org.retros.console.model.Game> {
        val steamId=credential("steam","steamid");require(Regex("[0-9]{17}").matches(steamId)) {"Enter your 17-digit SteamID64."}
        val response=JSONObject(http.get(url("https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/",mapOf("key" to credential("steam","key"),"steamid" to steamId,"include_appinfo" to "1","include_played_free_games" to "1")),ttlSeconds=300)).optJSONObject("response")
            ?: throw ServiceException("Steam returned no library. Check your key and game-details privacy settings.")
        if(!response.has("game_count"))throw ServiceException("Steam library is unavailable. Check account access and game-details privacy settings.")
        return response.optJSONArray("games")?.objects().orEmpty().take(10000).filter {it.optInt("appid")>0}.map {
            val id=it.getInt("appid");org.retros.console.model.Game(id="steam:$id",title=it.optString("name","Steam game $id").take(200),systemId="pc",uri="steam://rungameid/$id",root="steam:$steamId",providerId="gamenative",description="Steam library entry. Authenticate and download through your installed runtime; ownership and compatibility are checked there.")
        }
    }
    suspend fun search(provider: String,title: String,systemId: String): List<ArtworkCandidate> {
        require(title.isNotBlank()) { "Enter a game title." }
        return when(provider) {
            "steamgriddb" -> {
                val request="https://www.steamgriddb.com/api/v2/search/autocomplete/".toHttpUrl().newBuilder().addPathSegment(title.take(120)).build().toString()
                val j=JSONObject(http.get(request,mapOf("Authorization" to "Bearer ${credential(provider,"key")}"),86400))
                if(!j.optBoolean("success")) throw ServiceException("SteamGridDB could not complete the search.")
                j.optJSONArray("data")?.objects().orEmpty().map { ArtworkCandidate(it.getInt("id").toString(),it.getString("name"),provider,credit="SteamGridDB community") }
            }
            "screenscraper" -> {
              suspend fun find(query: String): List<ArtworkCandidate> {
                val params=ssParams()+mapOf("recherche" to query.take(120))+(Systems.byId(systemId).screenScraperId?.let { mapOf("systemeid" to it.toString()) } ?: emptyMap())
                val j=JSONObject(http.get(url("https://api.screenscraper.fr/api2/jeuRecherche.php",params),ttlSeconds=86400))
                val matches=j.optJSONObject("response")?.optJSONArray("jeux") ?: throw ServiceException("ScreenScraper did not return a game list. Check API access and your allowance.")
                return matches.objects().filter {it.optString("id").isNotBlank()}.map { game ->
                    val names=game.optJSONArray("noms")?.objects().orEmpty()
                    val name=(names.firstOrNull { it.optString("region") in listOf("wor","us","eu") } ?: names.firstOrNull())?.optString("text").orEmpty()
                    val covers=game.optJSONArray("medias")?.objects().orEmpty().filter {it.optString("type") in listOf("box-2D","box-2D-front") && it.optString("url").isNotBlank()}
                    val regions=listOf("wor","us","eu","uk")
                    val media=covers.minByOrNull {regions.indexOf(it.optString("region")).takeIf {index->index>=0} ?: regions.size}
                    val description=game.optJSONArray("synopsis")?.objects()?.firstOrNull { it.optString("langue") == "en" }?.optString("text").orEmpty()
                    val platform=game.optJSONObject("systeme")
                    val platformId=platform?.optString("id").orEmpty()
                    val mapped=if(platformId.isBlank()) "" else Systems.all.firstOrNull {it.screenScraperId?.toString()==platformId}?.id.orEmpty()
                    ArtworkCandidate(game.optString("id"),name,provider,media?.optString("url").orEmpty(),description,"ScreenScraper community",platform?.optString("text").orEmpty(),mapped,names.map {it.optString("text")}.filter {it.isNotBlank()}.toSet())
                }
              }
              val initial=find(title)
              // The provider can return [{}] for a full title whose punctuation
              // differs. One broader search improves discovery; adoption still
              // requires an exact title/official alias and the correct console.
              val shorter=title.replace(Regex("[^\\p{L}\\p{N}\\s]")," ").trim().split(Regex("\\s+")).take(2).joinToString(" ")
              val key=ArtworkMatching.titleKey(title)
              if(shorter.length>=3 && !shorter.equals(title,true) && initial.none {it.systemId==systemId && (ArtworkMatching.titleKey(it.title)==key || it.alternateTitles.any {alias->ArtworkMatching.titleKey(alias)==key})})
                  (initial+find(shorter)).distinctBy {it.id}
              else initial
            }
            "thegamesdb" -> {
                val j=JSONObject(http.get(url("https://api.thegamesdb.net/v1.1/Games/ByGameName",mapOf("apikey" to credential(provider,"key"),"name" to title.take(120),"fields" to "overview","include" to "boxart,platform")),ttlSeconds=86400))
                if(j.optInt("code") != 200) throw ServiceException("TheGamesDB rejected this search. Check your key and allowance.",if(j.optInt("code")==429) ServiceFailure.RATE_LIMIT else ServiceFailure.AUTH,if(j.optInt("code")==429) System.currentTimeMillis()+60_000 else 0)
                val art=j.optJSONObject("include")?.optJSONObject("boxart")
                val base=art?.optJSONObject("base_url")?.optString("medium").orEmpty()
                val platforms=j.optJSONObject("include")?.optJSONObject("platform")?.optJSONObject("data")
                j.optJSONObject("data")?.optJSONArray("games")?.objects().orEmpty().map { game ->
                    val id=game.getInt("id").toString()
                    val image=art?.optJSONObject("data")?.optJSONArray(id)?.objects()?.firstOrNull { it.optString("side") == "front" }?.optString("filename").orEmpty()
                    ArtworkCandidate(id,game.getString("game_title"),provider,if(base.isNotEmpty()&&image.isNotEmpty()) base+image else "",game.optString("overview"),"TheGamesDB community",platforms?.optJSONObject(game.optInt("platform").toString())?.optString("name").orEmpty())
                }
            }
            else -> throw ServiceException("Choose an artwork provider.")
        }
    }
    suspend fun media(candidate:ArtworkCandidate,kinds:Set<String>):Map<String,String> {
        if(candidate.provider!="screenscraper" || kinds.isEmpty())return emptyMap()
        val response=JSONObject(http.get(url("https://api.screenscraper.fr/api2/jeuInfos.php",ssParams()+("gameid" to candidate.id)),ttlSeconds=86400))
        val items=response.optJSONObject("response")?.optJSONObject("jeu")?.optJSONArray("medias")?.objects().orEmpty()
        val types=mapOf("boxfront" to listOf("box-2D","box-2D-front"),"boxback" to listOf("box-2D-back"),"box-3d" to listOf("box-3D"),"video" to listOf("video-normalized","video"),"manual" to listOf("manuel"))
        val regions=listOf("wor","us","eu","uk","jp")
        return kinds.mapNotNull {kind->val allowed=types[kind].orEmpty()
            val best=items.filter { it.optString("type") in allowed && it.optString("url").isNotBlank() }
                .minWithOrNull(compareBy({allowed.indexOf(it.optString("type"))},{regions.indexOf(it.optString("region")).let {r->if(r<0)99 else r}}))
            best?.let {kind to it.getString("url")}
        }.toMap()
    }
    suspend fun images(candidate: ArtworkCandidate): List<ArtworkCandidate> {
        if(candidate.provider != "steamgriddb") return listOf(candidate)
        val j=JSONObject(http.get("https://www.steamgriddb.com/api/v2/grids/game/${candidate.id}?dimensions=600x900&nsfw=false&humor=false&epilepsy=false&types=static",mapOf("Authorization" to "Bearer ${credential("steamgriddb","key")}"),86400))
        return j.optJSONArray("data")?.objects().orEmpty().map { candidate.copy(imageUrl=it.optString("url"),credit="SteamGridDB · ${it.optJSONObject("author")?.optString("name") ?: "community"}") }
    }
    suspend fun profile(force: Boolean=false): RaProfile {
        val j=JSONObject(http.get(url("https://retroachievements.org/API/API_GetUserSummary.php",mapOf("y" to credential("ra","key"),"u" to credential("ra","username"),"g" to "8","a" to "8")),ttlSeconds=if(force) 0 else 300))
        if(!j.has("TotalPoints")) throw ServiceException("RetroAchievements did not return a profile. Check username and Web API key.")
        return AchievementMedia.profile(j,credential("ra","username"))
    }
    suspend fun raHashes(console:Int):JSONObject {
        val request=url("https://retroachievements.org/dorequest.php",mapOf("r" to "systemgames","s" to console.toString()))
        val response=JSONObject(http.get(request,ttlSeconds=0))
        if(!response.optBoolean("Success"))throw ServiceException("RetroAchievements catalogue unavailable.")
        val result=JSONObject()
        val pattern=Regex("[a-f0-9]{32}")
        for(game in response.getJSONArray("Response").objects()){
            if(game.optInt("NumAchievements")<=0)continue
            val hashes=game.optJSONArray("SupportedHashes") ?: continue
            for(i in 0 until hashes.length()){
                val h=hashes.optString(i).lowercase()
                if(pattern.matches(h))result.put(h,game.getInt("ID"))
            }
        }
        return result
    }
    suspend fun raGames(systemId: String): List<Pair<Int,String>> {
        val system=Systems.byId(systemId).raId ?: throw ServiceException("RetroAchievements has no mapped system here.")
        val text=http.get(url("https://retroachievements.org/API/API_GetGameList.php",mapOf("y" to credential("ra","key"),"i" to system.toString(),"f" to "1")),ttlSeconds=86400)
        return JSONArray(text).objects().map { it.getInt("ID") to it.getString("Title") }
    }
    suspend fun progress(gameId: Int): AchievementProgress {
        require(gameId>0)
        val j=JSONObject(http.get(url("https://retroachievements.org/API/API_GetGameInfoAndUserProgress.php",mapOf("y" to credential("ra","key"),"u" to credential("ra","username"),"g" to gameId.toString())),ttlSeconds=60))
        if(!j.has("Title")) throw ServiceException("No achievement set was returned for this game.")
        val entries=j.optJSONObject("Achievements") ?: JSONObject()
        val achievements=entries.keys().asSequence().map { entries.getJSONObject(it) }.sortedBy { it.optInt("DisplayOrder") }.map { Achievement(it.getInt("ID"),it.getString("Title"),it.optString("Description"),it.optInt("Points"),!it.isNull("DateEarned") && it.optString("DateEarned").isNotBlank(),!it.isNull("DateEarnedHardcore") && it.optString("DateEarnedHardcore").isNotBlank(),AchievementMedia.badgeId(it.optString("BadgeName"))) }.toList()
        return AchievementProgress(gameId,j.getString("Title"),j.optInt("NumAwardedToUser"),j.optInt("NumAchievements"),achievements)
    }
}
