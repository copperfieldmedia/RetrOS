package org.retros.console.online

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.retros.console.data.SettingsRepository
import org.retros.console.library.GameMedia
import org.retros.console.library.MediaFile
import org.retros.console.model.Game
import java.io.File

object MediaScrapes {
    val choices=mapOf("boxes" to "Box artwork","video" to "Video previews","manual" to "PDF manuals")
    fun enabled(values:Map<String,String>)=choices.keys.filter {values["scrape_media_"+it]=="true"}.toSet()
    suspend fun migrateCovers(ctx:Context,repo:org.retros.console.data.LibraryRepository,root:String):Boolean=withContext(Dispatchers.IO) {
        val updates=linkedMapOf<String,List<MediaFile>>()
        var complete=true
        val art=File(ctx.filesDir,"artwork").canonicalFile
        for(g in repo.games.value.filter {it.root==root && !it.missing && it.artwork.isNotEmpty()}){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if(GameMedia.decode(g.media).any {it.kind=="image"})continue
            val f=File(g.artwork)
            if(!f.isFile || f.canonicalFile.parentFile!=art)continue
            try {
                val b=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(f.path,b)
                val ext=when(b.outMimeType){"image/jpeg"->"jpg";"image/png"->"png";"image/webp"->"webp";else->continue}
                updates[g.id]=listOf(GameMedia.publish(ctx,g,"image",f,ext))
            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){complete=false}
            if(updates.size>=64){repo.addMedia(updates);updates.clear();kotlinx.coroutines.yield()}
        }
        repo.addMedia(updates);complete
    }
    suspend fun store(ctx:Context,game:Game,candidate:ArtworkCandidate,cover:File?,services:OnlineServices,web:WebTransport):List<MediaFile> = withContext(Dispatchers.IO) {
        if(!game.root.startsWith("content:"))return@withContext emptyList()
        val result=mutableListOf<MediaFile>()
        val existing=GameMedia.decode(game.media).map {it.kind}.toSet()
        if(cover!=null && "image" !in existing) {
            val b=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(cover.path,b)
            val ext=when(b.outMimeType){"image/jpeg"->"jpg";"image/webp"->"webp";else->"png"}
            result+=GameMedia.publish(ctx,game,"image",cover,ext)
        }
        val options=enabled(SettingsRepository(ctx).settings.first().values)
        val wanted=(options-"boxes")+(if("boxes" in options)setOf("boxfront","boxback","box-3d") else emptySet())
        val missing=wanted-existing
        if(missing.isEmpty())return@withContext result
        val providerMatch=if(candidate.provider=="screenscraper")candidate else {
            if("screenscraper" !in services.configuredArtworkProviders())return@withContext result
            var selected:ArtworkCandidate?=null
            for(query in ArtworkMatching.queries(game)){
                val matches=services.search("screenscraper",query,game.systemId)
                when(val found=ArtworkMatching.choose(game,matches)){
                    is ArtworkMatching.Match.Selected->{selected=found.candidate;break}
                    is ArtworkMatching.Match.Review->break
                    else->Unit
                }
            }
            selected ?: return@withContext result
        }
        for((kind,url) in services.media(providerMatch,missing)) {
            val temp=File.createTempFile("scrape-media-",".tmp",ctx.cacheDir)
            try {val ext=web.downloadMedia(url,kind,temp);result+=GameMedia.publish(ctx,game,kind,temp,ext)}finally{temp.delete()}
        }
        result
    }
}
