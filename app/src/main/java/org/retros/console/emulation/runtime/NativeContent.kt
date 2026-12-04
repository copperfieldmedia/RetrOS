package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import java.io.*
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.util.zip.ZipInputStream

/** No arbitrary paths or executable content; native cores receive a bounded private staging file. */
object NativeContent {
    const val MAX_BYTES=64*1024*1024
    // Retained for this process's lifetime, including pending and retained Activity sessions.
    private val stagingDirectories=NativeStagingDirectories()
    data class Staged(val path: String,val bytes: ByteArray,val sha256: String,val discDirectory: File?=null,
                      private val descriptor: android.os.ParcelFileDescriptor?=null,private val wiiUTree: File?=null) {
        fun cleanup(){try {when {wiiUTree!=null->WiiUContent.cleanup(wiiUTree);discDirectory!=null->NativeDiscContent.cleanup(discDirectory);else->File(path).delete()}} finally {descriptor?.close()}}
    }
    fun stage(context: Context,uri: Uri,gameId: String,extension: String,allowed: Set<String>,disc: Boolean=false,rootUri: String="",relativePath: String="",arcade: Boolean=false,onProgress: (String)->Unit={},cancelled: ()->Boolean={false}): Staged {
        if(allowed==setOf("cp2"))return Cps2Content.stage(context,uri,extension,gameId,stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir),cancelled)
        if(disc && "3ds" in allowed && (extension in allowed || extension in setOf("zip","cia"))) {
            return ThreeDsContent.stage(context,uri,gameId,extension,stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir),allowed,onProgress,cancelled)
        }
        require(extension in allowed || extension=="zip" || (disc && extension=="7z" && "cue" in allowed)) {"This core does not accept that content format."}
        if(arcade)return NativeArcadeContent.stage(context,uri,gameId,rootUri,relativePath,stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir))
        if(disc) {
            if("wua" in allowed) return WiiUContent.stage(context,uri,gameId,extension,rootUri,relativePath,
                stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir),onProgress,cancelled)
            if(extension=="zip" && allowed==setOf("nds"))return NativeDiscContent.stageDsArchive(context,uri,gameId,stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir))
            if(extension in setOf("zip","7z") && "cue" in allowed)return NativeDiscArchive.stage(context,uri,gameId,extension,allowed,stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir),onProgress,cancelled)
            require(extension!="zip") {"Extract the disc archive into your game folder before playing."}
            return NativeDiscContent.stage(context,uri,gameId,extension,rootUri,relativePath,stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir))
        }
        val input=when {
            uri.scheme=="content" -> context.contentResolver.openInputStream(uri) ?: throw IOException("Game storage is unavailable.")
            org.retros.console.BuildConfig.DEBUG && uri.toString()=="retros-test://diagnostic" -> context.assets.open("native/retros-diagnostic.gb")
            else -> throw IllegalArgumentException("Choose a game through your library's storage permission.")
        }
        var suffix=extension
        var bytes=input.use {stream ->
            if(extension!="zip")readBounded(stream) else {
                var selected: ByteArray?=null;var entries=0;var expanded=0L
                ZipInputStream(stream).use {zip ->
                    while(true) {
                        val entry=zip.nextEntry ?: break
                        require(++entries<=128 && entry.name.length<=1024) {"Archive has too many entries."}
                        require(!entry.name.startsWith('/') && '\\' !in entry.name && ':' !in entry.name && entry.name.split('/').none {it==".."}) {"Archive contains an unsafe path."}
                        val payload=readBounded(zip,(MAX_BYTES-expanded).toInt());expanded+=payload.size
                        require(expanded<=MAX_BYTES) {"Expanded archive exceeds 64 MiB."}
                        if(!entry.isDirectory) {
                            val ext=entry.name.substringAfterLast('.',"").lowercase(java.util.Locale.ROOT)
                            if(ext in allowed){require(selected==null) {"Archive contains multiple games. Extract it and select one game."};selected=payload;suffix=ext}
                        }
                        zip.closeEntry()
                    }
                }; selected ?: throw IllegalArgumentException("No supported game was found in the archive.")
            }
        }
        require(bytes.isNotEmpty()) {"The game file is empty."}
        if(suffix=="smd") {
            val (format, payload) = normalizeSmd(bytes, "bin" in allowed)
            suffix = format
            bytes = payload
        }
        val folder=stagingDirectories.directory(context.cacheDir,context.noBackupFilesDir)
        val target=File.createTempFile(storageKey(gameId).take(24)+"-",".$suffix",folder)
        try{SessionStorage.atomic(target,bytes)}catch(failure: Exception){target.delete();throw failure}
        return Staged(target.absolutePath,bytes,digest(bytes))
    }

    /** Identify verified raw cartridges and preserve supported interleaved SMD containers. */
    private fun normalizeSmd(bytes: ByteArray,rawAllowed: Boolean): Pair<String,ByteArray> {
        val unsupported="Unsupported SMD container. Supply a complete, verified Mega Drive ROM."
        val headerSize=512;val blockSize=16*1024;val halfBlock=blockSize/2
        val payloadSize=bytes.size-headerSize
        // Match the pinned BlastEm is_smd_format() checks, including its split-file rejection.
        val acceptedHeader=bytes.size>=headerSize && bytes[1]==3.toByte() && bytes[8]==0xaa.toByte() && bytes[9]==0xbb.toByte() && (3..7).all {bytes[it]==0.toByte()}
        if(acceptedHeader) {
            require(payloadSize>0 && payloadSize%blockSize==0) {unsupported}
            require(bytes[2]==0.toByte()) {"Split SMD files are not supported. Supply a complete ROM dump instead."}
            return "smd" to bytes
        }
        require(rawAllowed) {unsupported}
        if (completeRawMegaDrive(bytes)) return "bin" to bytes
        require(payloadSize>0 && payloadSize%blockSize==0) {unsupported}
        val raw=ByteArray(payloadSize)
        for(block in 0 until payloadSize step blockSize)for(index in 0 until halfBlock) {
            raw[block+index*2]=bytes[headerSize+block+halfBlock+index]
            raw[block+index*2+1]=bytes[headerSize+block+index]
        }
        require(completeRawMegaDrive(raw)) {unsupported}
        return "bin" to raw
    }

    private fun completeRawMegaDrive(raw: ByteArray): Boolean {
        if (raw.size < 512 || raw.size % 2 != 0) return false
        fun unsignedInt(offset: Int): Long {
            var value=0L
            for(index in offset until offset+4)value=(value shl 8) or (raw[index].toLong() and 255)
            return value
        }
        return raw[0x100]=='S'.code.toByte() && raw[0x101]=='E'.code.toByte() && raw[0x102]=='G'.code.toByte() && raw[0x103]=='A'.code.toByte() &&
            unsignedInt(0x1a0)==0L && unsignedInt(0x1a4)==raw.size.toLong()-1
    }

    internal fun readBounded(stream: InputStream,limit: Int=MAX_BYTES): ByteArray {
        val output=ByteArrayOutputStream();val buffer=ByteArray(32768)
        while (true) {
            var size=stream.read(buffer)
            if(size<0)break
            if(size==0) {
                val byte=stream.read()
                if(byte<0)break
                buffer[0]=byte.toByte()
                size=1
            }
            require(output.size().toLong()+size<=limit) { "Content exceeds the size limit." }
            output.write(buffer,0,size)
        }
        return output.toByteArray()
    }
}

/** The OS releases ownership on process death; another owner may then reclaim abandoned copies. */
internal class NativeStagingDirectories: Closeable {
    private val owners=mutableMapOf<File,Pair<FileChannel,FileLock>>()
    private val stagedName=Regex("[a-f0-9]{24}--?[0-9]+\\.[a-z0-9]{1,16}(?:\\.(?:new|bak))?")

    @Synchronized fun directory(cache: File,ownershipDirectory: File): File {
        val root=cache.canonicalFile
        val folder=File(root,"native-content").apply {check(mkdirs() || isDirectory)}.canonicalFile
        require(folder.parentFile==root) {"Native staging must stay in the private cache."}
        if(folder in owners)return folder
        // Keep the lock outside cache: Android may evict cache files while a process still runs.
        check(ownershipDirectory.mkdirs() || ownershipDirectory.isDirectory)
        val channel=RandomAccessFile(File(ownershipDirectory,".native-content.lock"),"rw").channel
        val lock=try {channel.tryLock()} catch(_: OverlappingFileLockException) {null}
        catch(failure: Exception){channel.close();throw failure}
        if(lock==null){channel.close();throw IOException("Native staging is already owned by another process.")}
        try {
            // No recursion or foreign names: only the files this staging implementation creates.
            val files=folder.listFiles() ?: throw IOException("Native staging could not be inspected.")
            for(file in files)if(stagedName.matches(file.name) && (java.nio.file.Files.isSymbolicLink(file.toPath()) || (file.isFile && file.canonicalFile.parentFile==folder))) {
                if(!file.delete() && file.exists())throw IOException("An abandoned native staging copy could not be removed.")
            }
            for(file in files)if(file.isDirectory && file.canonicalFile.parentFile==folder && file.name.matches(Regex("[a-f0-9]{24}--?[0-9]+\\.disc")))NativeDiscContent.cleanup(file)
            for(file in files)if(file.isDirectory && WiiUContent.stagingName.matches(file.name))WiiUContent.cleanup(file)
            owners[folder]=channel to lock
            return folder
        }catch(failure: Exception){try{lock.release()}finally{channel.close()};throw failure}
    }

    @Synchronized override fun close() {
        try {owners.values.forEach {(channel,lock)->try{lock.release()}finally{channel.close()}}}
        finally {owners.clear()}
    }
}
