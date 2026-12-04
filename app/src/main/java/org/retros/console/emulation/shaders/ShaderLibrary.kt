package org.retros.console.emulation.shaders

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

internal data class ShaderEntry(val id:String,val title:String,val file:String,val pack:String,val asset:Boolean=false)
internal data class ShaderDownload(val id:String,val title:String,val detail:String,val preset:String,val files:Map<String,String>)
internal data class ShaderInventory(val installed:List<ShaderEntry>,val available:List<ShaderDownload>)
internal object ShaderLibrary {
    private const val glslSource="glsl-shaders/a35069864b4bf30f8c8e740d57206543fb7e745e"
    private const val slangSource="slang-shaders/5abc83746610d90cced73d6fbe66538a2335fee1"
    private const val maxPack=64L*1024*1024
    private const val maxFile=8L*1024*1024
    private val bundled=listOf(
        ShaderEntry("crt-soft","Soft CRT","crt.glslp","video-shaders",true),
        ShaderEntry("lcd-grid","LCD pixel grid","lcd.glslp","video-shaders",true))
    private fun root(c:Context)=File(c.filesDir,"video-shaders")
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(Locale.ROOT,it.toInt() and 255)}
    private fun digest(bytes:ByteArray)=hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun fileIn(dir:File,path:String):File {
        val safe=ShaderPresetReader.path("",path)
        return File(dir,safe).canonicalFile.also {require(it.toPath().startsWith(dir.canonicalFile.toPath())) {"File is outside shader pack."}}
    }
    private fun entries(dir:File):List<ShaderEntry> {
        val index=File(dir,"installed.json")
        if(!index.isFile)return emptyList()
        val json=JSONArray(index.readText())
        return (0 until json.length()).map { i -> val e=json.getJSONObject(i)
            ShaderEntry(e.getString("id"),e.getString("title"),e.getString("file"),dir.name)
        }
    }
    fun inventory(c:Context):ShaderInventory {
        val installed=bundled+root(c).listFiles().orEmpty().filter {it.isDirectory && !it.name.startsWith('.')}.flatMap(::entries).sortedBy {it.title}
        val index=JSONArray(c.assets.open("video-shaders/catalogue.json").bufferedReader().use {it.readText()})
        val remote=(0 until index.length()).map { i -> val o=index.getJSONObject(i);val files=o.getJSONObject("files")
            ShaderDownload(o.getString("id"),o.getString("title"),o.getString("detail"),o.getString("preset"),files.keys().asSequence().associateWith(files::getString))
        }
        return ShaderInventory(installed,remote.filter {candidate->installed.none {it.id==candidate.id}})
    }
    fun load(c:Context,entry:ShaderEntry):ShaderPreset=ShaderPresetReader.read(entry.file){path->
        if(entry.asset)c.assets.open("${entry.pack}/$path").use {it.readBytes()}
        else fileIn(File(root(c),entry.pack),path).readBytes()
    }
    fun load(c:Context,id:String):ShaderPreset {
        val entry=inventory(c).installed.find {it.id==id} ?: error("This shader pack is missing. Install it again or choose Off.")
        return load(c,entry)
    }
    private fun write(source:InputStream,file:File,limit:Long):Long {
        file.parentFile?.mkdirs()
        val buffer=ByteArray(32768);var size=0L
        file.outputStream().use {dst->while(true) {
            val read=source.read(buffer);if(read<0)break
            size+=read;require(size<=limit) {"Shader pack exceeds its size limit."};dst.write(buffer,0,read)
        }}
        return size
    }
    private fun publish(c:Context,key:String,fill:(File)->List<ShaderEntry>):List<ShaderEntry> {
        val parent=root(c).apply {mkdirs()};val target=File(parent,key)
        if(target.isDirectory)return entries(target)
        val stage=File(parent,".stage-"+UUID.randomUUID()).apply {check(mkdir())}
        try {
            val found=fill(stage)
            require(found.isNotEmpty()) {"The pack has no GLSL or Slang preset."}
            val index=JSONArray()
            for(entry in found){
                ShaderPresetReader.read(entry.file){fileIn(stage,it).readBytes()}
                index.put(JSONObject().put("id",entry.id).put("title",entry.title).put("file",entry.file))
            }
            File(stage,"installed.json").writeText(index.toString())
            check(stage.renameTo(target) || target.isDirectory) {"Could not install shader pack."}
            return entries(target)
        } finally { if(stage.exists())stage.deleteRecursively() }
    }
    fun download(c:Context,item:ShaderDownload):ShaderEntry = publish(c,item.id){stage->
        for((path,hash) in item.files){
            val file=fileIn(stage,path)
            val repository=if(item.preset.endsWith(".slangp"))slangSource else glslSource
            val request=URL("https://raw.githubusercontent.com/libretro/$repository/$path").openConnection() as HttpURLConnection
            try {
                request.instanceFollowRedirects=false;request.connectTimeout=12000;request.readTimeout=18000
                check(request.responseCode==200) {"Shader server returned HTTP ${request.responseCode}."}
                request.inputStream.use {write(it,file,maxFile)}
                check(digest(file.readBytes())==hash) {"Downloaded shader failed verification. Try again."}
            } finally {request.disconnect()}
        }
        listOf(ShaderEntry(item.id,item.title,item.preset,item.id))
    }.single()

    fun importZip(c:Context,uri:Uri):List<ShaderEntry> {
        val archive=File.createTempFile("shader-import-",".zip",c.cacheDir)
        try {
            requireNotNull(c.contentResolver.openInputStream(uri)) {"Cannot open this shader pack."}.use {write(it,archive,maxPack)}
            val md=MessageDigest.getInstance("SHA-256")
            archive.inputStream().use {stream->val b=ByteArray(32768);while(true){val n=stream.read(b);if(n<0)break;md.update(b,0,n)}}
            val key="pack-"+hex(md.digest()).take(32)
            return publish(c,key){stage->
                val presetFiles=mutableListOf<String>()
                val names=mutableSetOf<String>();var total=0L;var count=0
                ZipFile(archive).use {zip->for(e in zip.entries().asSequence()){
                    require(++count<=4096) {"Too many files in shader pack."}
                    if(e.isDirectory)continue
                    val name=ShaderPresetReader.path("",e.name)
                    require(names.add(name.lowercase(Locale.ROOT))) {"Duplicate file in shader pack."}
                    if(name.substringAfterLast('.').lowercase() !in setOf("glslp","glsl","slangp","slang","inc","h","hpp","png","jpg","jpeg","bmp","tga","txt"))continue
                    val file=fileIn(stage,name)
                    total+=zip.getInputStream(e).use {write(it,file,minOf(maxFile,maxPack-total))}
                    if(name.endsWith(".glslp",true) || name.endsWith(".slangp",true))presetFiles+=name
                }}
                require(presetFiles.size<=96) {"Import a smaller preset collection."}
                presetFiles.sorted().map {path->ShaderEntry("user-"+digest("$key/$path".toByteArray()).take(32),
                    path.substringAfterLast('/').substringBeforeLast('.').replace('-',' ').replace('_',' '),path,key)}
            }
        } finally {archive.delete()}
    }
}
