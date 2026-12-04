package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException

internal object ThreeDsContent {
    private const val reserve=128L*1024*1024
    private const val cacheLimit=8L*1024*1024*1024
    private val cachedFile=Regex("[a-f0-9]{64}\\.cxi")
    private val rawExtensions=setOf("3ds","cci","cxi","app","cia")

    fun stage(context: Context,uri: Uri,gameId: String,extension: String,folder: File,allowed: Set<String>,
              message: (String)->Unit,cancelled: ()->Boolean): NativeContent.Staged {
        val original=if(extension=="zip") NativeDiscContent.stageHandheldArchive(context,uri,gameId,folder,allowed+"cia",NativeDiscContent.MAX_DISC_BYTES,message,cancelled)
            else NativeDiscContent.cartridge(context,uri,gameId,extension,folder,message,cancelled)
        try {
            val source=File(original.path)
            if(source.extension.lowercase() !in rawExtensions)return original
            val prepared=RandomAccessFile(source,"r").use { input ->
                val cia=if(source.extension.equals("cia",true)) ThreeDsPackage.read(input) else null
                val image=if(cia==null)ThreeDsImage.inspect(input) else null
                // Preserve the core's direct loading of plain cartridges and conventional homebrew.
                if(cia==null && (image==null || image.markedPlain))return original
                val cache=File(context.cacheDir,"prepared-3ds-v1")
                val keys=File(context.filesDir,"native-firmware")
                cached(cache,original.sha256,cia?.size ?: requireNotNull(image).length,message,cancelled,
                    lease={output->lease(output,folder,gameId,original.sha256)}) { target, progress ->
                    val imported by lazy { ThreeDsKeys.load(keys) }
                    if(cia!=null)cia.extract(input,target,{ imported },progress)
                    else target.outputStream().buffered().use { out->
                        ThreeDsImage.readRegion(input,image!!.offset,image.length,progress){bytes,n->out.write(bytes,0,n)}
                    }
                    message("Verifying the 3DS game")
                    RandomAccessFile(target,"rw").use { output ->
                        val executable=requireNotNull(ThreeDsImage.inspect(output)){"The package does not contain a 3DS executable."}
                        require(executable.offset==0L && (cia==null || executable.titleId==cia.title)) { "The game does not match its 3DS package." }
                        if(output.length()!=executable.length)output.setLength(executable.length)
                        executable.prepare(output,{ imported },progress)
                    }
                    check(ThreeDsNative.markVerified(target.path)) { "Could not finish preparing the verified 3DS game." }
                }
            }
            original.cleanup()
            return prepared
        } catch(failure:Throwable) { original.cleanup();throw failure }
    }

    @Synchronized private fun cached(directory: File,identity: String,expectedSize: Long,message: (String)->Unit,
        cancelled: ()->Boolean,lease:(File)->NativeContent.Staged,build:(File,ThreeDsProgress)->Unit): NativeContent.Staged {
        require(identity.matches(Regex("[0-9a-f]{64}")) && expectedSize in 512..NativeDiscContent.MAX_DISC_BYTES)
        check(directory.isDirectory || directory.mkdirs()) { "The 3DS preparation cache is unavailable." }
        RandomAccessFile(File(directory,".lock"),"rw").use { lockFile->lockFile.channel.lock().use {
            fun checkActive(){if(cancelled())throw CancellationException("Game preparation cancelled.")}
            checkActive()
            val result=File(directory,"$identity.cxi")
            if(result.isFile && runCatching { RandomAccessFile(result,"r").use {f->
                    val image=ThreeDsImage.inspect(f);image!=null && image.offset==0L && image.markedPlain && image.length==f.length()
                } }.getOrDefault(false)) {
                result.setLastModified(System.currentTimeMillis())
                return lease(result)
            }
            val leftover=File(directory,"preparing.part")
            if(leftover.exists())check(leftover.delete()) { "Could not reclaim an interrupted 3DS preparation." }
            val others=directory.listFiles().orEmpty().filter{it!=result && cachedFile.matches(it.name)}.sortedBy(File::lastModified)
            var used=others.sumOf(File::length)
            for(old in others) {
                if(used+expectedSize<=cacheLimit && directory.usableSpace>=expectedSize+reserve)break
                val size=old.length();if(old.delete())used-=size
            }
            require(directory.usableSpace>=expectedSize+reserve) {
                "Preparing this 3DS game needs ${(expectedSize+reserve+1048575)/1048576} MiB of free storage."
            }
            message("Preparing the 3DS game")
            var next=32L*1024*1024;var processed=0L
            try {
                build(leftover) { bytes->
                    checkActive();processed+=bytes
                    if(processed>=next){message("Preparing 3DS game · ${processed/1048576} MiB processed");next=processed+32L*1024*1024}
                }
                checkActive()
                RandomAccessFile(leftover,"rw").use{it.fd.sync()}
                Files.move(leftover.toPath(),result.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                return lease(result)
            } finally { leftover.delete() }
        }}
    }

    /** Hold an independent reference even when Android reclaims the cache during play. */
    private fun lease(file: File,folder: File,gameId: String,identity: String): NativeContent.Staged {
        val link=File.createTempFile(storageKey(gameId).take(24)+"-",".cxi",folder)
        var fd: ParcelFileDescriptor?=null
        try {
            check(link.delete())
            if(runCatching {Os.link(file.path,link.path)}.isFailure) {
                fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
                Os.symlink("/proc/self/fd/${fd.fd}",link.path)
            }
            return NativeContent.Staged(link.path,byteArrayOf(),identity,descriptor=fd)
        } catch(failure:Throwable){fd?.close();link.delete();throw failure}
    }
}
