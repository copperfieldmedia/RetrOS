package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.retros.console.library.RomFolders
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Disc images are copied in bounded chunks, never retained as a JVM byte array. */
internal object NativeDiscContent {
    const val MAX_DISC_BYTES=8L*1024*1024*1024
    private const val RESERVE_BYTES=128L*1024*1024
    private val cueFile=Regex("(?im)^(\\s*FILE\\s+)(?:\"([^\"]+)\"|([^\\s]+))(\\s+[^\\r\\n]+)$")
    data class CueReference(val path: String,val start: Int,val end: Int,val prefix: String,val suffix: String)

    internal fun gdiReferences(text: String): List<CueReference> {
        require(text.length<=1024*1024 && '\u0000' !in text) {"The GDI descriptor is invalid."}
        val lines=text.lineSequence().filter {it.isNotBlank()}.toList()
        val count=lines.firstOrNull()?.trim()?.toIntOrNull()
        require(count!=null && count in 1..99 && lines.size==count+1) {"The GDI track count is invalid."}
        val pattern=Regex("(?m)^([ \\t]*([0-9]+)[ \\t]+[0-9]+[ \\t]+[04][ \\t]+(?:2048|2336|2352)[ \\t]+)(?:\"([^\"]+)\"|([^\\s]+))([ \\t]+[0-9]+[ \\t]*\\r?)$")
        val matches=pattern.findAll(text).toList()
        require(matches.size==count && matches.map {it.groupValues[2].toIntOrNull()}==(1..count).toList()) {"An unsupported GDI track entry was found."}
        return matches.map {m->
            val path=m.groupValues[3].ifBlank {m.groupValues[4]}.replace('\\','/');safeRelative(path)
            require(path.substringAfterLast('.',"").lowercase() in setOf("bin","raw","iso")) {"Unsupported GDI track format."}
            CueReference(path,m.range.first,m.range.last+1,m.groupValues[1],m.groupValues[5])
        }
    }

    internal fun cueReferences(text: String): List<CueReference> {
        require(text.length<=1024*1024 && '\u0000' !in text) {"The disc descriptor is invalid."}
        val matches=cueFile.findAll(text).toList()
        require(matches.size in 1..99) {"The CUE file must reference between one and 99 tracks."}
        require(Regex("(?im)^\\s*FILE\\b").findAll(text).count()==matches.size) {"An unsupported CUE track entry was found."}
        return matches.map {m->
            val name=m.groupValues[2].ifBlank {m.groupValues[3]}.replace('\\','/')
            safeRelative(name)
            require(name.substringAfterLast('.',"").lowercase() in setOf("bin","img","wav","aiff","aif","iso")) {"Unsupported CUE track format."}
            CueReference(name,m.range.first,m.range.last+1,m.groupValues[1],m.groupValues[4])
        }
    }
    internal fun safeRelative(path: String): List<String> {
        val parts=path.split('/')
        require(path.length in 1..1024 && ':' !in path && '\\' !in path && parts.size<=32 && parts.all {it.isNotBlank() && it!="." && it!=".." && it.none(Char::isISOControl)}) {"Disc references must remain inside the game folder."}
        return parts
    }
    internal fun copy(stream: InputStream,target: File,limit: Long=MAX_DISC_BYTES,progress: (Long)->Unit={}): Pair<Long,String> {
        val hash=MessageDigest.getInstance("SHA-256");var total=0L;val buffer=ByteArray(256*1024)
        target.outputStream().buffered().use {out->
            while(true) {
                val count=stream.read(buffer);if(count<0)break;if(count==0)continue
                require(total+count<=limit) {"Game content exceeds the supported size limit."}
                if(total%(16*1024*1024)<buffer.size)require(target.parentFile!!.usableSpace>RESERVE_BYTES) {"There is not enough free space to prepare this disc. Free some phone storage and retry."}
                progress(total+count)
                out.write(buffer,0,count);hash.update(buffer,0,count);total+=count
            }
        }
        require(total>0) {"The disc image is empty."}
        return total to hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun cartridge(context: Context,uri: Uri,gameId: String,extension: String,folder: File,
                  progress: (String)->Unit,cancelled: ()->Boolean,limit: Long=MAX_DISC_BYTES,identity: String?=null): NativeContent.Staged {
        require(uri.scheme=="content") { "Choose a cartridge through the library." }
        val target=File.createTempFile(storageKey(gameId).take(24)+"-",".$extension",folder)
        var fd: android.os.ParcelFileDescriptor?=null
        val reporter=CartridgeProgress(progress,cancelled)
        try {
            fd=runCatching { context.contentResolver.openFileDescriptor(uri,"r") }.getOrNull()
            val descriptor=fd
            if(descriptor!=null && descriptor.statSize in 1..limit) {
                val readable=runCatching {
                    check(target.delete())
                    android.system.Os.symlink("/proc/self/fd/${descriptor.fd}",target.path)
                    target.inputStream().use { check(it.channel.size()==descriptor.statSize && it.read()>=0) }
                }.isSuccess
                if(readable) {
                    // Wii U uses persistent in-game files and has no content-bound state envelope.
                    if(identity!=null)return NativeContent.Staged(target.path,byteArrayOf(),identity,descriptor=descriptor)
                    val hash=MessageDigest.getInstance("SHA-256");val scratch=ByteArray(256*1024);var size=0L
                    target.inputStream().use { input ->
                        while(true){val n=input.read(scratch);if(n<0)break;size+=n;require(size<=limit);hash.update(scratch,0,n);reporter.update(size)}
                    }
                    require(size==descriptor.statSize) { "The cartridge changed while RetrOS was reading it." }
                    return NativeContent.Staged(target.path,byteArrayOf(),hash.digest().toHexString(),descriptor=descriptor)
                }
                target.delete()
            }
            fd?.close();fd=null
            val hash=context.contentResolver.openInputStream(uri)?.use {copy(it,target,limit,reporter::update).second} ?: error("The cartridge is unavailable.")
            return NativeContent.Staged(target.path,byteArrayOf(),hash)
        } catch(failure: Throwable){target.delete();fd?.close();throw failure}
    }
    fun stage(context: Context,uri: Uri,gameId: String,extension: String,rootUri: String,relativePath: String,folder: File): NativeContent.Staged {
        require(uri.scheme=="content") {"Choose a disc through your library's storage permission."}
        val seed=File.createTempFile(storageKey(gameId).take(24)+"-",".disc",folder)
        check(seed.delete() && seed.mkdir()) {"Disc staging could not be created."}
        try {
            val target=File(seed,"game.$extension")
            val hash=if(extension !in setOf("cue","gdi")) {
                context.contentResolver.openInputStream(uri)?.use {copy(it,target,when(extension){"nds"->512L*1024*1024;"nsp","xci","nro"->64L*1024*1024*1024;else->MAX_DISC_BYTES}).second} ?: error("The game is unavailable.")
            } else {
                require(rootUri.isNotBlank() && relativePath.isNotBlank()) {"Rescan the game folder to locate the CUE tracks."}
                val parts=safeRelative(relativePath)
                val root=RomFolders.open(context,Uri.parse(rootUri))
                val parent=parts.dropLast(1).fold(root) {dir,name->find(dir,name).takeIf {it.isDirectory} ?: error("The game folder is unavailable.")}
                val original=context.contentResolver.openInputStream(uri)?.use {NativeContent.readBounded(it,1024*1024).toString(Charsets.UTF_8)} ?: error("The CUE file is unavailable.")
                val refs=if(extension=="gdi")gdiReferences(original) else cueReferences(original);val copied=linkedMapOf<String,Pair<String,String>>()
                var total=0L
                for(ref in refs)if(ref.path !in copied) {
                    val file=safeRelative(ref.path).fold(parent) {dir,name->find(dir,name)}
                    require(file.isFile) {"A CUE track is unavailable: ${ref.path}"}
                    val local="track-${copied.size}.${ref.path.substringAfterLast('.').lowercase()}"
                    val result=context.contentResolver.openInputStream(file.uri)?.use {copy(it,File(seed,local),MAX_DISC_BYTES-total)} ?: error("A disc track could not be opened.")
                    total+=result.first;copied[ref.path]=local to result.second
                }
                var normalized=original
                for(ref in refs.asReversed())normalized=normalized.replaceRange(ref.start,ref.end,ref.prefix+"\""+copied.getValue(ref.path).first+"\""+ref.suffix)
                target.writeText(normalized)
                // Bind states to the descriptor and every referenced track, independent of temporary names.
                digest((original+"\n"+copied.entries.joinToString("\n"){it.key+":"+it.value.second}).toByteArray())
            }
            // Keep subchannel data beside the renamed image. The core looks for game.sbi.
            if(extension in setOf("cue","chd","bin","img","iso","pbp") && rootUri.isNotBlank() && relativePath.isNotBlank()) {
                val parts=safeRelative(relativePath)
                val root=RomFolders.open(context,Uri.parse(rootUri))
                val parent=parts.dropLast(1).fold(root) {dir,name->find(dir,name)}
                val name=parts.last().substringBeforeLast('.')+".sbi"
                val sidecar=parent.findFile(name) ?: parent.listFiles().singleOrNull {it.name?.equals(name,true)==true}
                if(sidecar!=null) {
                    require(sidecar.isFile) {"The SBI sidecar is not a file."}
                    context.contentResolver.openInputStream(sidecar.uri)?.use {copy(it,File(seed,"game.sbi"),1024L*1024)} ?: error("The disc's SBI file could not be opened.")
                }
            }
            return NativeContent.Staged(target.absolutePath,byteArrayOf(),hash,seed)
        }catch(failure: Throwable){cleanup(seed);throw failure}
    }
    fun stageDsArchive(context: Context,uri: Uri,gameId: String,folder: File)=
        stageHandheldArchive(context,uri,gameId,folder,setOf("nds"),512L*1024*1024)
    fun stageHandheldArchive(context: Context,uri: Uri,gameId: String,folder: File,allowed: Set<String>,limit: Long,
                             onProgress: (String)->Unit={},cancelled: ()->Boolean={false}): NativeContent.Staged {
        require(uri.scheme=="content") {"Choose a game through your library's storage permission."}
        val seed=File.createTempFile(storageKey(gameId).take(24)+"-",".disc",folder)
        check(seed.delete() && seed.mkdir())
        try {
            var selected: String?=null;var entries=0;var expanded=0L;var target: File?=null
            val reporter=CartridgeProgress(onProgress,cancelled)
            context.contentResolver.openInputStream(uri)?.use {input->java.util.zip.ZipInputStream(input).use {zip->
                val scratch=ByteArray(32768)
                while(true) {
                    val entry=zip.nextEntry ?: break
                    require(++entries<=128 && entry.name.length<=1024) {"Archive has too many entries."}
                    safeRelative(entry.name.removeSuffix("/"))
                    val ext=entry.name.substringAfterLast('.',"").lowercase(java.util.Locale.ROOT)
                    if(!entry.isDirectory && ext in allowed) {
                        require(selected==null) {"Archive contains multiple games. Extract it and select one game."}
                        val image=File(seed,"game.$ext");target=image
                        val result=copy(zip,image,limit-expanded){reporter.update(expanded+it)};expanded+=result.first;selected=result.second
                    } else while(true) {
                        val size=zip.read(scratch);if(size<0)break;expanded+=size
                        reporter.update(expanded)
                        require(expanded<=limit) {"The expanded cartridge archive exceeds its size limit."}
                    }
                    zip.closeEntry()
                }
            }} ?: error("The game archive is unavailable.")
            return NativeContent.Staged(requireNotNull(target){"No supported game was found in the archive."}.absolutePath,byteArrayOf(),requireNotNull(selected),seed)
        }catch(failure: Throwable){cleanup(seed);throw failure}
    }
    private class CartridgeProgress(val report: (String)->Unit,val cancelled: ()->Boolean) {
        private var next=0L
        fun update(bytes: Long) {
            if(cancelled())throw java.util.concurrent.CancellationException()
            if(bytes>=next){report("Preparing cartridge · ${bytes/(1024*1024)} MiB");next=bytes+32L*1024*1024}
        }
    }
    private fun find(directory: DocumentFile,name: String): DocumentFile {
        require(directory.isDirectory) {"The disc reference is not a folder."}
        return directory.findFile(name) ?: directory.listFiles().singleOrNull {it.name?.equals(name,ignoreCase=true)==true} ?: error("Missing disc file: $name")
    }
    fun cleanup(folder: File) {
        val canonical=folder.canonicalFile
        require(canonical.parentFile?.name=="native-content" && canonical.name.matches(Regex("[a-f0-9]{24}--?[0-9]+\\.disc")))
        // This implementation creates a flat directory; never follow links or descend into foreign paths.
        canonical.listFiles()?.forEach {if(it.isFile && it.canonicalFile.parentFile==canonical)it.delete()}
        canonical.delete()
    }
}
