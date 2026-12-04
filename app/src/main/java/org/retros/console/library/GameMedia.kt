package org.retros.console.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.retros.console.model.Game
import java.io.File
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class MediaFile(val kind: String, val name: String, val uri: String)
data class MediaCandidate(val scope: String, val file: MediaFile, val stem: String)

object GameMedia {
    val folders = listOf("images", "manuals", "guides", "videos")
    private val imageTypes = setOf("jpg","jpeg","png","webp")
    private val imageSuffixes = listOf("boxfront","boxback","box-2d","box-3d","fanart","marquee","thumb","image","cover","box")
    private val variant = Regex("""\s*(?:\([^)]*\)|\[[^]]*])""")
    private fun textKey(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT).replace(Regex("[’']"),"").replace(Regex("[^a-z0-9]+")," ").trim()
    fun candidate(scope: String, folder: String, name: String, uri: String): MediaCandidate? {
        if('/' in name && !folder.equals("guides",true))return null
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if(folder.equals("guides",true) && '/' in name){
            val parts=runCatching{LibraryStorage.parts(name)}.getOrNull() ?: return null
            if(parts.size !in 2..8 || parts.any {it.startsWith(".") || it.length>180})return null
            val assets=setOf("html","htm","css","js","json","svg","png","webp","jpg","jpeg","gif","woff","woff2","ttf","pdf")
            if(ext !in assets)return null
            val index=parts.size==2 && parts.last().lowercase(Locale.ROOT) in setOf("index.htm","index.html","index.pdf")
            return MediaCandidate(scope,MediaFile(if(index)"guide" else "guide-asset",name,uri),parts.first().removeSuffix("_files").removeSuffix(".assets").removeSuffix("-guide").substringBefore("--"))
        }
        val base = name.substringBeforeLast('.')
        val kind = when(folder.lowercase(Locale.ROOT)) {
            "images" -> if (ext in imageTypes) imageSuffixes.firstOrNull { base.endsWith("-" + it,true) } ?: "image" else return null
            "videos" -> if (ext in setOf("mp4","m4v","webm","mkv")) "video" else return null
            "manuals" -> if (ext == "pdf") "manual" else return null
            "guides" -> if (ext in setOf("html","htm","pdf")) "guide" else return null
            else -> return null
        }
        val stem = if (base.endsWith("-" + kind,true)) base.dropLast(kind.length+1) else base
        return MediaCandidate(scope,MediaFile(kind,name,uri),stem.substringBefore("--"))
    }
    fun encode(files: List<MediaFile>): String = if(files.isEmpty()) "" else JSONArray().also { a ->
        files.distinctBy { it.uri }.sortedBy { it.name }.forEach { a.put(JSONArray().put(it.kind).put(it.name).put(it.uri)) }
    }.toString()
    fun decode(value: String): List<MediaFile> = if(value.isEmpty()) emptyList() else runCatching {
        val a=JSONArray(value)
        (0 until a.length()).map { i-> a.getJSONArray(i).let { MediaFile(it.getString(0),it.getString(1),it.getString(2)) } }
    }.getOrDefault(emptyList())
    fun cover(files: List<MediaFile>) = listOf("boxfront","box-2d","cover","image","thumb","box-3d","box").firstNotNullOfOrNull { kind->files.find { it.kind==kind } }
    fun associate(games: List<Game>, candidates: List<MediaCandidate>): List<Game> {
        if(candidates.isEmpty()) return games.map { if(it.media.isEmpty()) it else it.copy(media="") }
        val byGame=mutableMapOf<String,MutableList<MediaFile>>()
        for((scope,items) in candidates.groupBy { it.scope }) {
            val prefix=if(scope.isBlank()) "" else "$scope/"
            val scoped=games.filter { it.relativePath.startsWith(prefix,true) }
            val names=scoped.groupBy { it.relativePath.substringAfterLast('/').substringBeforeLast('.').lowercase(Locale.ROOT) }
            val simple=scoped.groupBy { textKey(variant.replace(it.relativePath.substringAfterLast('/').substringBeforeLast('.'),"")) }
            for(item in items) {
                val key=textKey(variant.replace(item.stem,""))
                val matches=names[item.stem.lowercase(Locale.ROOT)] ?: simple[key] ?: if(item.file.kind=="guide") {
                    val words=key.split(' ').filter { it.length>=3 }.toSet()
                    val scores=simple.mapValues { (title,_)->title.split(' ').filter { it.length>=3 && it !in setOf("the","legend","game","nintendo","edition") }.distinct().count { it in words } }
                    val best=scores.maxOfOrNull { it.value } ?: 0
                    val titles=scores.filterValues { it==best }.keys
                    if(best>=2 && titles.size==1) simple[titles.first()] else null
                } else null
                if(!matches.isNullOrEmpty() && matches.map {it.systemId to it.relativePath.substringBeforeLast('.').lowercase(Locale.ROOT)}.distinct().size==1)
                    matches.forEach {g->byGame.getOrPut(g.uri){mutableListOf()}.add(item.file)}
            }
        }
        return games.map { it.copy(media=encode(byGame[it.uri].orEmpty())) }
    }
    fun directory(kind: String) = when(kind) { "manual"->"manuals"; "guide","guide-asset"->"guides"; "video"->"videos"; else->"images" }
    fun systemParent(context: Context, game: Game): DocumentFile {
        var dir=RomFolders.open(context,Uri.parse(game.root))
        val parts=game.relativePath.split('/').dropLast(1)
        val system=parts.indexOfLast { SystemFolders.system(it)==game.systemId || RomFolderCatalog.names.any { n->RomFolderCatalog.sameName(n,it) } }
        for(part in if(system<0) emptyList() else parts.take(system+1)) dir=dir.findFile(part)?.takeIf { it.isDirectory } ?: error("Reconnect the ROM folder.")
        return dir
    }
    fun localFiles(context:Context,game:Game):List<MediaFile> {
        val root=File(context.getExternalFilesDir("library-media") ?: context.filesDir,org.retros.console.emulation.runtime.storageKey(game.uri))
        if(!root.isDirectory)return emptyList()
        return folders.flatMap {folder->val base=File(root,folder);if(!base.isDirectory)emptyList() else base.walkTopDown().maxDepth(if(folder=="guides")8 else 1).filter {it.isFile}.mapNotNull {candidate("",folder,it.relativeTo(base).invariantSeparatorsPath,Uri.fromFile(it).toString())?.file}.toList()}
    }
    fun mime(ext: String)=when(ext.lowercase(Locale.ROOT)) {
        "png"->"image/png"; "webp"->"image/webp"; "jpg","jpeg"->"image/jpeg"; "pdf"->"application/pdf"; "html","htm"->"text/html"
        "webm"->"video/webm"; "mkv"->"video/x-matroska"; else->"video/mp4"
    }
    suspend fun publish(context: Context, game: Game, kind: String, src: File, extension: String, suffix: String=kind, originalName:String?=null): MediaFile {
        val ext=extension.lowercase(Locale.ROOT)
        val stem=game.relativePath.substringAfterLast('/').substringBeforeLast('.')
        val name=originalName ?: "$stem-$suffix.$ext"
        if('/' in name){
            require(candidate("","guides",name,"")?.file?.kind==kind)
            val parts=LibraryStorage.parts(name);var dir=systemParent(context,game)
            if(!dir.canWrite()){
                val base=File(context.getExternalFilesDir("library-media") ?: context.filesDir,org.retros.console.emulation.runtime.storageKey(game.uri)+"/guides")
                val out=File(base,name);val parent=requireNotNull(out.parentFile)
                check(parent.isDirectory || parent.mkdirs())
                if(!out.exists()){val temp=File.createTempFile(".media-",".tmp",parent);try{src.copyTo(temp,true);check(temp.renameTo(out) || out.isFile)}finally{temp.delete()}}
                return MediaFile(kind,name,Uri.fromFile(out).toString())
            }
            for(part in listOf("guides")+parts.dropLast(1))dir=dir.findFile(part)?.also{check(it.isDirectory)} ?: requireNotNull(dir.createDirectory(part))
            val leaf=parts.last()
            dir.findFile(leaf)?.let{check(it.isFile);return MediaFile(kind,name,it.uri.toString())}
            val temp=requireNotNull(dir.createFile("application/octet-stream",".retros-part-"+java.util.UUID.randomUUID()))
            var done=false
            try{context.contentResolver.openOutputStream(temp.uri,"wt")!!.use {out->src.inputStream().use {it.copyTo(out)}}
                currentCoroutineContext().ensureActive();check(temp.length()==src.length() && dir.findFile(leaf)==null && temp.renameTo(leaf))
                done=true;return MediaFile(kind,name,temp.uri.toString())
            }finally{if(!done)temp.delete()}
        }
        require(!name.startsWith(".") && name.substringAfterLast('.').equals(ext,true))
        require(candidate("",directory(kind),name,"")!=null && name.none { it in "/\\" || it.isISOControl() } && name.length<245)
        val tree=Uri.parse(game.root)
        if(tree.authority=="com.android.externalstorage.documents" && context.checkUriPermission(tree,android.os.Process.myPid(),android.os.Process.myUid(),android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED){
            val dirs=game.relativePath.split('/').dropLast(1)
            val idx=dirs.indexOfLast {SystemFolders.system(it)==game.systemId || RomFolderCatalog.names.any {n->RomFolderCatalog.sameName(n,it)}}
            val rootId=RomFolders.documentId(tree)
            val parentId=if(idx<0)rootId else rootId+(if(rootId.endsWith(':'))"" else "/")+dirs.take(idx+1).joinToString("/")
            val parent=Docs.buildDocumentUriUsingTree(tree,parentId)
            val dirId=parentId+(if(parentId.endsWith(':'))"" else "/")+directory(kind)
            val dir=Docs.buildDocumentUriUsingTree(tree,dirId)
            fun exists(u:Uri)=DocumentFile.fromSingleUri(context,u)?.exists()==true
            if(!exists(dir))requireNotNull(Docs.createDocument(context.contentResolver,parent,Docs.Document.MIME_TYPE_DIR,directory(kind)))
            val target=Docs.buildDocumentUriUsingTree(tree,"$dirId/$name")
            if(exists(target))return MediaFile(kind,name,target.toString())
            val tmp=requireNotNull(Docs.createDocument(context.contentResolver,dir,"application/octet-stream",".retros-part-"+java.util.UUID.randomUUID()))
            var published=false
            try {
                context.contentResolver.openOutputStream(tmp,"wt")!!.use {out->src.inputStream().use {input->input.copyTo(out)}}
                currentCoroutineContext().ensureActive()
                require(DocumentFile.fromSingleUri(context,tmp)?.length()==src.length())
                if(exists(target))return MediaFile(kind,name,target.toString())
                val final=requireNotNull(Docs.renameDocument(context.contentResolver,tmp,name))
                published=true;return MediaFile(kind,name,final.toString())
            }finally{if(!published)runCatching{Docs.deleteDocument(context.contentResolver,tmp)}}
        }
        val parent=systemParent(context,game)
        if(!parent.canWrite()) {
            val fallback=File(context.getExternalFilesDir("library-media") ?: context.filesDir,org.retros.console.emulation.runtime.storageKey(game.uri)+"/"+directory(kind)).apply {check(isDirectory || mkdirs())}
            val target=File(fallback,name)
            if(!target.isFile) {
                val temp=File.createTempFile(".media-",".tmp",fallback)
                try {src.copyTo(temp,true);check(temp.renameTo(target) || target.isFile)} finally {temp.delete()}
            }
            return MediaFile(kind,name,Uri.fromFile(target).toString())
        }
        val dir=parent.findFile(directory(kind)) ?: parent.createDirectory(directory(kind)) ?: error("Media folder unavailable.")
        val existing=dir.findFile(name)
        if(existing!=null) { require(existing.isFile); return MediaFile(kind,name,existing.uri.toString()) }
        val temp=dir.createFile("application/octet-stream",".retros-part-"+java.util.UUID.randomUUID()) ?: error("Cannot create media.")
        var committed=false
        try {
            context.contentResolver.openOutputStream(temp.uri,"wt")!!.use { out->src.inputStream().use { input->
                val buf=ByteArray(65536);while(true){currentCoroutineContext().ensureActive();val n=input.read(buf);if(n<0)break;out.write(buf,0,n)}
            } }
            check(temp.length()==src.length() && dir.findFile(name)==null && temp.renameTo(name)) {"Could not finish writing media."}
            committed=true
            return MediaFile(kind,name,temp.uri.toString())
        } finally { if(!committed)temp.delete() }
    }
}
