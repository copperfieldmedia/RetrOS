package org.retros.console.emulation.runtime

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Private, bounded and recoverable firmware import. No system files are downloaded or bundled. */
internal object NativeSwitchFiles {
    private const val MAX_FILE=256L*1024*1024
    private const val MAX_TOTAL=2L*1024*1024*1024
    private val name=Regex("[a-fA-F0-9]{32}\\.nca",RegexOption.IGNORE_CASE)
    private fun parent(root: File)=File(root,"nand/system/Contents").apply {check(mkdirs() || isDirectory)}
    private inline fun <T> locked(root: File,action: ()->T): T {
        check(root.mkdirs() || root.isDirectory)
        return java.io.RandomAccessFile(File(root,".retros-firmware.lock"),"rw").use {file->file.channel.lock().use {action()}}
    }
    @Synchronized fun recover(root: File)=locked(root) {recoverLocked(root)}
    private fun recoverLocked(root: File) {
        val parent=parent(root);val target=File(parent,"registered");val previous=File(parent,".retros-previous")
        if(!target.exists() && previous.isDirectory)check(previous.renameTo(target)) {"Could not recover Switch firmware."}
        if(target.isDirectory && previous.exists())check(previous.deleteRecursively())
        val incoming=File(parent,".retros-incoming");if(incoming.exists())check(incoming.deleteRecursively())
    }
    @Synchronized fun install(root: File,input: InputStream,cancelCheck: ()->Unit={}): Int=locked(root) {
        recoverLocked(root)
        val parent=parent(root);val incoming=File(parent,".retros-incoming");check(incoming.mkdir())
        val target=File(parent,"registered");val previous=File(parent,".retros-previous")
        var committed=false;var count=0;var total=0L
        val names=mutableSetOf<String>()
        val bounded=object: FilterInputStream(input) {
            var compressed=0L
            fun add(n: Int): Int {if(n>0){compressed+=n;require(compressed<=768L*1024*1024) {"Firmware ZIP exceeds 768 MiB."}};return n}
            override fun read()=super.read().also {if(it>=0)add(1)}
            override fun read(b: ByteArray,off: Int,len: Int)=add(`in`.read(b,off,len))
        }
        try {
            ZipInputStream(bounded).use {zip->
                while(true) {
                    cancelCheck();val entry=zip.nextEntry ?: break
                    require(++count<=2048) {"Too many firmware files."}
                    val parts=entry.name.replace('\\','/').split('/').filter {it.isNotEmpty()}
                    require(!entry.name.startsWith('/') && parts.size in 1..3 && parts.none {it=="." || it==".." || ':' in it}) {"Invalid firmware ZIP path."}
                    if(entry.isDirectory){zip.closeEntry();continue}
                    val file=parts.last().lowercase(java.util.Locale.ROOT)
                    require(name.matches(file) && names.add(file)) {"Choose a firmware ZIP containing uniquely named NCA files."}
                    require(entry.size<=MAX_FILE) {"Firmware file is too large."}
                    var size=0L
                    File(incoming,file).outputStream().use {output->
                        val buffer=ByteArray(128*1024)
                        while(true){cancelCheck();val n=zip.read(buffer);if(n<0)break;size+=n;total+=n
                            require(size<=MAX_FILE && total<=MAX_TOTAL) {"Firmware exceeds the import limit."};output.write(buffer,0,n)}
                    }
                    require(size>=0xc00 && (entry.size<0 || size==entry.size)) {"A firmware NCA is truncated."}
                    zip.closeEntry()
                }
            }
            require(names.isNotEmpty()) {"No firmware NCA files were found."}
            cancelCheck()
            if(target.exists())check(target.renameTo(previous)) {"Existing firmware could not be preserved."}
            if(!incoming.renameTo(target)){if(previous.exists())previous.renameTo(target);error("Firmware could not be installed.")}
            committed=true
            if(previous.exists())previous.deleteRecursively()
            names.size
        }finally {
            if(!committed && incoming.exists())incoming.deleteRecursively()
            if(!target.exists() && previous.exists())previous.renameTo(target)
        }
    }
}
