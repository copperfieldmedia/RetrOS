package org.retros.console.transfer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.data.*
import org.retros.console.library.*
import org.retros.console.model.*
import org.retros.console.online.*
import org.retros.console.theme.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** This API is reachable only after TransferServer's certificate-pinned pairing check. */
class ConsoleManagement(private val context: Context,private val library: LibraryRepository,
    private val settings: SettingsRepository,private val vault: CredentialVault,private val services: OnlineServices,
    private val web: WebTransport,private val batch: BatchArtwork,private val files: LibraryFiles,private val monitor: LibraryMonitor) {
    private val operations=Mutex()
    private data class Snapshot(val id: String,val created: Long,val games: List<Game>,val folders: Map<String,String>)
    private var snapshot: Snapshot?=null
    private data class Choice(val game: Game,val candidate: ArtworkCandidate,val expires: Long)
    private val choices=linkedMapOf<String,Choice>()
    private fun game(id: String)=library.games.value.firstOrNull {it.id==id && !it.demo && !it.missing}
        ?: throw IllegalArgumentException("Game is unavailable. Refresh the library.")
    private fun array(values: Iterable<String>)=JSONArray().apply {values.forEach(::put)}
    private fun artworkFile(game: Game)=File(game.artwork).takeIf {game.artwork.isNotBlank() && it.parentFile?.canonicalFile==File(context.filesDir,"artwork").canonicalFile && it.isFile && it.length()<=12*1024*1024}
    private fun publicCover(game:Game)=GameMedia.cover(GameMedia.decode(game.media))
    private fun artworkKey(game: Game):String {
        val local=artworkFile(game)
        val key=if(local!=null)"${local.name}:${local.length()}:${local.lastModified()}" else publicCover(game)?.uri ?: return ""
        return TransferProtocol.digest(key.toByteArray())
    }
    private fun gameThumbnail(game:Game):String {
        artworkFile(game)?.let{return thumbnail(it)}
        val cover=requireNotNull(publicCover(game))
        val uri=android.net.Uri.parse(cover.uri)
        val file=File.createTempFile("companion-cover-",".image",context.cacheDir)
        try{
            context.contentResolver.openInputStream(uri)!!.use {input->file.outputStream().use {out->
                val buffer=ByteArray(65536);var total=0L
                while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=20*1024*1024);out.write(buffer,0,n)}
            }}
            return thumbnail(file)
        }finally{file.delete()}
    }
    suspend fun backup(type:String,output:java.io.OutputStream) = org.retros.console.online.CollectionBackup.export(context,library,type,output)
    suspend fun restore(type:String,input:java.io.InputStream):String {
        batch.pause();val result=org.retros.console.online.CollectionBackup.restore(context,library,type,input);monitor.request();return result
    }
    suspend fun handle(operation: String,body: JSONObject): JSONObject=withContext(Dispatchers.IO) {operations.withLock {
        when(operation) {
            "games"->games(body)
            "artwork"->{val game=game(body.getString("id"));val key=artworkKey(game)
                require(key.isNotBlank() && key==body.getString("key")) {"Artwork changed. Refresh the library."}
                JSONObject().put("mime","image/jpeg").put("data",gameThumbnail(game))}
            "game/update"->{val current=game(body.getString("id"));val title=body.optString("title",current.title).trim()
                require(title.isNotBlank() && title.length<=200 && title.none(Char::isISOControl)) {"Enter a title up to 200 characters."}
                val system=body.optString("system",current.systemId);require(Systems.all.any {it.id==system}) {"Unknown system."}
                library.update(current.id){it.copy(title=title,titleOverride=it.titleOverride || title!=it.title,favourite=body.optBoolean("favourite",it.favourite),systemId=system,systemOverride=it.systemOverride || system!=it.systemId,providerId=if(system!=it.systemId)"" else it.providerId,raGameId=if(system!=it.systemId)0 else it.raGameId)}
                JSONObject().put("message","Game updated.")}
            "delete/plan"->{val ids=body.getJSONArray("ids");require(ids.length() in 1..100);val plan=files.planDelete(List(ids.length()){ids.getString(it)})
                JSONObject().put("token",plan.token).put("titles",array(plan.titles)).put("files",array(plan.files)).put("bytes",plan.bytes).put("keptShared",plan.keptShared)}
            "delete/commit"->{require(body.optBoolean("confirmed")) {"Confirm the listed files before deletion."};batch.pause()
                try {JSONObject().put("deleted",files.delete(body.getString("token")))}finally {monitor.request()}}
            "accounts"->accounts()
            "account/save"->{val provider=account(body);val values=body.getJSONObject("fields")
                require(values.keys().asSequence().all {key->provider.fields.any {it.key==key}}) {"Unknown account field."}
                val pending=values.keys().asSequence().associateWith {key->values.getString(key).also {require(it.length<=4096 && it.none(Char::isISOControl)) {"Invalid account value."}}}
                require(pending.isNotEmpty()) {"Enter at least one account value."};batch.pause()
                if(provider.id=="ra" && ((pending.containsKey("username") && pending["username"]!=vault.read("ra.username")) || !pending["password"].isNullOrBlank()))vault.write("ra.token","")
                pending.forEach {(key,value)->vault.write("${provider.id}.$key",value)}
                if(provider.id=="ra")AchievementCache(vault).clear();web.clearCache();AccountUpdates.changed(provider.id)
                JSONObject().put("message","Saved securely on the console. Test the connection to verify access.")}
            "account/test"->JSONObject().put("message",services.test(account(body).id))
            "account/clear"->{val provider=account(body);require(body.optBoolean("confirmed"));batch.pause();vault.clear(provider.id)
                if(provider.id=="ra")AchievementCache(vault).clear();web.clearCache();AccountUpdates.changed(provider.id);JSONObject().put("message","Account removed from the console.")}
            "scrape/status"->scrapeStatus()
            "scrape/start"->{val system=body.getString("system");val provider=body.getString("provider");services.checkArtworkCredentials(provider)
                body.optJSONObject("media")?.let {choices->
                    for(key in MediaScrapes.choices.keys)if(choices.has(key))settings.option("scrape_media_"+key,choices.getBoolean(key).toString())
                }
                batch.prepare(library.games.value,system,provider,body.optBoolean("replace"),"screenscraper" in services.configuredArtworkProviders() && org.retros.console.online.MediaScrapes.enabled(settings.settings.first().values).isNotEmpty());startScrape();scrapeStatus()}
            "scrape/pause"->{batch.pause();scrapeStatus()}
            "scrape/resume"->{require(batch.progress.value.retryAt<=System.currentTimeMillis()) {"The provider allowance has not reset yet."};startScrape();scrapeStatus()}
            "scrape/search"->{val game=game(body.getString("id"));val query=body.optString("query",ArtworkMatching.searchTitle(game.title)).trim();require(query.length in 1..200)
                val matches=services.search(body.getString("provider"),query,game.systemId).take(100)
                trimChoices(matches.size)
                JSONObject().put("matches",JSONArray().apply {matches.forEach {candidate->val token=UUID.randomUUID().toString();choices[token]=Choice(game,candidate,System.currentTimeMillis()+10*60_000)
                    put(JSONObject().put("token",token).put("title",candidate.title).put("system",candidate.system).put("hasArtwork",candidate.imageUrl.isNotBlank()).put("provider",candidate.provider))}})}
            "scrape/images"->{val choice=choice(body);val images=services.images(choice.candidate).take(40)
                trimChoices(images.size)
                JSONObject().put("matches",JSONArray().apply {images.forEach {candidate->val token=UUID.randomUUID().toString();choices[token]=choice.copy(candidate=candidate)
                    put(JSONObject().put("token",token).put("title",candidate.title).put("system",candidate.system).put("hasArtwork",candidate.imageUrl.isNotBlank()).put("provider",candidate.provider))}})}
            "scrape/preview"->{val candidate=choice(body).candidate;require(candidate.imageUrl.isNotBlank())
                val temp=File.createTempFile("companion-art-",".image",context.cacheDir)
                try {web.artwork(candidate.imageUrl,temp);JSONObject().put("mime","image/jpeg").put("data",thumbnail(temp))}finally {temp.delete()}}
            "scrape/apply"->{val choice=choice(body);require(choice.candidate.imageUrl.isNotBlank()) {"Select a cover first."}
                val current=game(choice.game.id);require(current.title==choice.game.title && current.systemId==choice.game.systemId && current.artwork==choice.game.artwork) {"Game changed. Search again."}
                val applied=LibraryScrapeBackend(context,library,services,web).apply(current,choice.candidate,"companion-${UUID.randomUUID()}")
                require(applied) {"Game changed. Refresh and try again."};choices.remove(body.getString("token"));JSONObject().put("message","Artwork saved.")}
            "settings"->preferences()
            "settings/save"->{val values=body.getJSONObject("values");val proposed=values.keys().asSequence().associateWith {values.getString(it)}
                proposed.forEach {(key,value)->require(RemoteSettings.valid(key,value)) {"Unsupported console setting."}}
                proposed.forEach {(key,value)->settings.option(key,value)};preferences()}
            "theme/save"->{settings.compareAndSetTheme(body.getString("revision"),ThemeSpec.parse(body.getJSONObject("theme").toString()));preferences()}
            "scan"->{monitor.request();JSONObject().put("message","Library refresh requested.")}
            else->throw IllegalArgumentException("Unsupported console operation.")
        }
    }}
    private fun account(body: JSONObject)=Accounts.all.find {it.id==body.getString("provider")} ?: throw IllegalArgumentException("Unknown account provider.")
    private fun choice(body: JSONObject)=choices[body.getString("token")]?.takeIf {it.expires>=System.currentTimeMillis()} ?: throw IllegalArgumentException("Search expired. Search again.")
    private fun trimChoices(incoming: Int) {
        choices.entries.removeAll {it.value.expires<System.currentTimeMillis()}
        while(choices.size+incoming>300)choices.remove(choices.keys.first())
    }
    private fun startScrape(){ContextCompat.startForegroundService(context,Intent(context,ArtworkService::class.java))}
    private suspend fun games(body: JSONObject): JSONObject {
        val offset=body.optInt("offset",0);val supplied=body.optString("snapshot")
        val selected=if(supplied.isBlank()) {
            require(offset==0);library.refresh()
            Snapshot(UUID.randomUUID().toString(),System.currentTimeMillis(),library.games.value.filter {!it.missing && !it.demo}.sortedWith(compareBy({it.systemId},{it.title.lowercase()},{it.id})),settings.settings.first().folders.associate {it.uri to it.name}).also {snapshot=it}
        }else snapshot?.takeIf {it.id==supplied && System.currentTimeMillis()-it.created in 0..300_000} ?: throw IllegalArgumentException("Library snapshot expired. Refresh it.")
        require(offset in 0..selected.games.size && offset%100==0)
        val page=selected.games.drop(offset).take(100)
        return JSONObject().put("snapshot",selected.id).put("total",selected.games.size).put("offset",offset).put("next",if(offset+page.size<selected.games.size)offset+page.size else -1)
            .put("games",JSONArray().apply {page.forEach {g->put(JSONObject().put("id",g.id).put("title",g.title).put("system",g.systemId).put("systemName",Systems.byId(g.systemId).name)
                .put("path",g.relativePath).put("source",selected.folders[g.root].orEmpty()).put("size",g.size).put("favourite",g.favourite)
                .put("playedMillis",g.playedMillis).put("playCount",g.playCount).put("playtime",playtimeLabel(g.playedMillis)).put("artwork",artworkKey(g)).put("canDelete",g.root.startsWith("content://")))}})
    }
    private fun thumbnail(file: File): String {
        val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,bounds)
        require(bounds.outWidth in 1..16000 && bounds.outHeight in 1..16000 && bounds.outWidth.toLong()*bounds.outHeight<=40_000_000) {"Artwork is not a supported image."}
        val options=BitmapFactory.Options().apply {inSampleSize=1;while(maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize>512)inSampleSize*=2}
        val bitmap=BitmapFactory.decodeFile(file.path,options) ?: error("Cannot decode cover")
        return try {val output=ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,78,output);require(output.size()<=256*1024);Base64.encodeToString(output.toByteArray(),Base64.NO_WRAP)}finally {bitmap.recycle()}
    }
    private fun accounts()=JSONObject().put("providers",JSONArray().apply {Accounts.all.forEach {provider->put(JSONObject().put("id",provider.id).put("name",provider.name).put("detail",provider.detail).put("url",provider.url)
        .put("fields",JSONArray().apply {provider.fields.forEach {field->put(JSONObject().put("key",field.key).put("label",field.label).put("secret",field.secret).put("configured",vault.read("${provider.id}.${field.key}").isNotBlank()))}}))}})
    private fun scrapeStatus()=batch.progress.value.let {b->JSONObject().put("status",b.status).put("system",b.system).put("provider",b.provider).put("total",b.items.size).put("done",b.done).put("retryAt",b.retryAt).put("message",b.message)
        .put("results",JSONArray().apply {b.items.filter {it.result.isNotBlank()}.takeLast(100).forEach {put(JSONObject().put("title",it.title).put("result",it.result))}})}
    private suspend fun preferences(): JSONObject {
        val current=settings.settings.first();val theme=current.theme.json()
        return JSONObject().put("theme",JSONObject(theme)).put("revision",TransferProtocol.digest(theme.toByteArray())).put("palette",companionPalette(current.theme))
            .put("values",JSONObject().apply {RemoteSettings.defaults.forEach {(key,value)->put(key,current.values[key] ?: value)}})
            .put("systems",JSONArray().apply {Systems.all.filter {it.id !in setOf("android","pc","stream","unknown")}.forEach {put(JSONObject().put("id",it.id).put("name",it.name))}})
            .put("packs",array(StudioIcons.packs)).put("presets",JSONArray().apply {StudioIcons.presets.forEach {put(JSONObject().put("name",it.name).put("studio",it.spec.json()))}})
    }
}

object RemoteSettings {
    val defaults=mapOf("keep_awake" to "false","transfer_auto" to "false","pc_enabled" to "false","screen_brightness" to "","scrape_media_boxes" to "false","scrape_media_video" to "false","scrape_media_manual" to "false")
    fun valid(key: String,value: String)=key in defaults && if(key=="screen_brightness")value.isEmpty() || (value.toFloatOrNull()?.let {it.isFinite() && it in .05f..1f}==true) else value in setOf("true","false")
}
