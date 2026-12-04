package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/** Unpack one disc, keeping all paths flat and private. Never extract archive paths to disk. */
internal object NativeDiscArchive {
    private const val MAX_ENTRIES=256
    private const val MAX_DICTIONARY_KIB=96*1024
    private val tracks=setOf("bin","img","iso","wav","aiff","aif","raw")
    private data class Entry(val path: String,val file: File,val hash: String)

    fun stage(context: Context,uri: Uri,gameId: String,extension: String,allowed: Set<String>,folder: File,onProgress: (String)->Unit={},cancelled: ()->Boolean={false}): NativeContent.Staged {
        require(uri.scheme=="content") {"Choose a disc through your library's storage permission."}
        val seed=File.createTempFile(storageKey(gameId).take(24)+"-",".disc",folder)
        check(seed.delete() && seed.mkdir()) {"Disc staging could not be created."}
        try {
            context.contentResolver.openInputStream(uri)?.use {input->
                return unpack(input,extension,allowed,seed,onProgress=onProgress,cancelled=cancelled)
            } ?: error("The game archive is unavailable.")
        }catch(failure: Throwable){NativeDiscContent.cleanup(seed);throw failure}
    }

    internal fun unpack(input: InputStream,extension: String,allowed: Set<String>,seed: File,limit: Long=NativeDiscContent.MAX_DISC_BYTES,onProgress: (String)->Unit={},cancelled: ()->Boolean={false}): NativeContent.Staged {
        require(extension in setOf("zip","7z")) {"Unsupported disc archive."}
        val files=linkedMapOf<String,Entry>();val names=hashSetOf<String>()
        val supported=allowed+tracks+setOf("sbi")
        var count=0;var expanded=0L;var expandedSize=-1L;var lastProgress=0L
        fun progress(bytes: Long,total: Long=expandedSize,label: String="Preparing game") {
            if(cancelled())throw java.util.concurrent.CancellationException("Game preparation cancelled")
            val now=System.nanoTime()
            if(lastProgress==0L || now-lastProgress>=250_000_000L || bytes==total) {
                lastProgress=now
                onProgress(if(total>0)"$label · ${(100*bytes/total).coerceIn(0,100)}%" else "$label · ${bytes/(1024*1024)} MB")
            }
        }
        progress(0)
        fun entry(name: String,directory: Boolean,size: Long,stream: InputStream) {
            require(++count<=MAX_ENTRIES) {"The disc archive contains too many files."}
            val path=name.replace('\\','/').removeSuffix("/")
            NativeDiscContent.safeRelative(path)
            require(names.add(path.lowercase(Locale.ROOT))) {"The archive has duplicate or ambiguous filenames."}
            require(size<0 || size<=limit-expanded) {"Expanded disc archive exceeds the size limit."}
            val ext=path.substringAfterLast('.',"").lowercase(Locale.ROOT)
            if(!directory && ext in supported) {
                val target=File(seed,"entry-$count.$ext")
                val perFile=if(ext in setOf("cue","gdi","sbi"))minOf(limit-expanded,1024L*1024) else limit-expanded
                val result=NativeDiscContent.copy(stream,target,perFile) {progress(expanded+it)}
                expanded+=result.first;files[path.lowercase(Locale.ROOT)]=Entry(path,target,result.second)
            } else {
                val buffer=ByteArray(32768)
                while(true) {val n=stream.read(buffer);if(n<0)break;expanded+=n;require(expanded<=limit) {"Expanded disc archive exceeds the size limit."};progress(expanded)}
            }
        }
        if(extension=="zip")ZipInputStream(input).use {zip->
            while(true) {
                val item=zip.nextEntry ?: break
                entry(item.name,item.isDirectory,item.size,zip);zip.closeEntry()
            }
        } else {
            // 7z needs a seekable file. This compressed copy is bounded and removed before boot.
            val archive=File(seed,"source.7z")
            try {
                NativeDiscContent.copy(input,archive,limit) {progress(it,-1,"Reading game")}
                SevenZFile.builder().setFile(archive).setMaxMemoryLimitKiB(MAX_DICTIONARY_KIB).get().use {seven->
                    var entries=0;expandedSize=0
                    for(item in seven.entries) {
                        require(++entries<=MAX_ENTRIES && item.size>=0 && item.size<=limit-expandedSize) {"The disc archive exceeds the supported limits."}
                        expandedSize+=item.size
                    }
                    lastProgress=0;progress(0)
                    while(true) {
                        val item=seven.nextEntry ?: break
                        require(!item.isAntiItem && (!item.hasWindowsAttributes || item.windowsAttributes and 0x400==0)) {"Unsupported archive entry."}
                        val stream=object: InputStream() {
                            override fun read()=seven.read()
                            override fun read(buffer: ByteArray,offset: Int,length: Int)=seven.read(buffer,offset,length)
                        }
                        entry(item.name ?: error("The archive contains an unnamed file."),item.isDirectory,item.size,stream)
                    }
                }
            }finally{archive.delete()}
        }
        progress(expanded,expanded)
        val descriptors=files.values.filter {it.file.extension in setOf("cue","gdi") && it.file.extension in allowed}
        require(descriptors.size<=1) {"The archive contains multiple discs. Extract it and select one disc."}
        val main: Entry
        val contentHash: String
        if(descriptors.isNotEmpty()) {
            main=descriptors.single()
            val original=main.file.readText()
            val refs=if(main.file.extension=="gdi")NativeDiscContent.gdiReferences(original) else NativeDiscContent.cueReferences(original)
            val parent=main.path.substringBeforeLast('/',"").let {if(it.isEmpty())"" else "$it/"}
            val copied=linkedMapOf<String,Entry>()
            for(ref in refs)copied.getOrPut(ref.path) {requireNotNull(files[(parent+ref.path).lowercase(Locale.ROOT)]) {"Missing disc track in archive: ${ref.path}"}}
            val used=copied.values.toSet()+main
            require(files.values.none {it !in used && it.file.extension in allowed}) {"The archive contains multiple games. Extract it and select one game."}
            var normalized=original
            for(ref in refs.asReversed())normalized=normalized.replaceRange(ref.start,ref.end,ref.prefix+"\""+copied.getValue(ref.path).file.name+"\""+ref.suffix)
            main.file.writeText(normalized)
            // Same identity as the equivalent loose CUE/GDI and tracks, not the archive container.
            contentHash=digest((original+"\n"+copied.entries.joinToString("\n"){it.key+":"+it.value.hash}).toByteArray())
        } else {
            val candidates=files.values.filter {it.file.extension in allowed}
            require(candidates.size==1) {if(candidates.isEmpty())"No supported disc image was found in the archive." else "The archive contains multiple images or tracks. Supply a CUE file or select one disc."}
            main=candidates.single();contentHash=main.hash
        }
        val target=File(seed,"game.${main.file.extension}")
        check(main.file.renameTo(target)) {"The disc could not be prepared."}
        files[(main.path.substringBeforeLast('.')+".sbi").lowercase(Locale.ROOT)]?.let {sidecar->
            check(sidecar.file.renameTo(File(seed,"game.sbi"))) {"The disc's SBI file could not be prepared."}
        }
        return NativeContent.Staged(target.absolutePath,byteArrayOf(),contentHash,seed)
    }
}
