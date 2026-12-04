package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.retros.console.emulation.catalog.CoreFirmware
import org.retros.console.library.LibraryStorage
import org.retros.console.library.RomFolders
import org.retros.console.library.WiiUTitle
import java.io.File
import java.nio.file.Files
import java.util.Locale

internal object WiiUContent {
    private const val LIMIT=64L*1024*1024*1024
    val stagingName=Regex("wiiu-[a-zA-Z0-9-]+")
    private val sharedFonts = mapOf("CafeCn.ttf" to 9664448L, "CafeKr.ttf" to 5626464L,
        "CafeStd.ttf" to 5363768L, "CafeTw.ttf" to 6593548L)

    fun system(context: Context, firmware: File, options: Map<String,String> = emptyMap()): File {
        val cemu=File(firmware,"Cemu").apply {check(isDirectory || mkdirs())}
        linkImport(File(firmware,"keys.txt"), File(cemu,"keys.txt"), replace=true)
        val fonts = File(cemu, "resources/sharedFonts").apply { check(isDirectory || mkdirs()) }
        for ((name, size) in sharedFonts) {
            val target = File(fonts, name)
            if (target.length() != size) context.assets.open("native-supplies/wiiu/sharedFonts/$name").use {
                SessionStorage.atomic(target, it.readBytes().also { bytes -> check(bytes.size.toLong() == size) })
            }
        }
        val portable="NewSuperMarioBrosU/Graphics/Portable"
        for(pack in listOf("NewSuperMarioBrosU/Workarounds/CrashFix",portable)) {
            val assetDir="native-supplies/wiiu/$pack"
            val destination=File(cemu,"graphicPacks/$pack").apply {check(isDirectory || mkdirs())}
            for(name in context.assets.list(assetDir).orEmpty()) {
                val asset=context.assets.open("$assetDir/$name").use {it.readBytes()}
                val shipped=if(pack==portable && name=="rules.txt") portableRules(asset,options["cemu_internal_resolution"]) else asset
                val target=File(destination,name)
                if(!target.isFile || target.length()!=shipped.size.toLong() || !target.readBytes().contentEquals(shipped))
                    SessionStorage.atomic(target,shipped)
            }
        }
        return firmware
    }

    internal fun portableRules(template: ByteArray, resolution: String?): ByteArray {
        val scale=resolution?.removeSuffix("x")?.toDoubleOrNull()
            ?.takeIf { it in setOf(0.25,0.5,0.75,1.0,1.5,2.0,3.0) } ?: 1.0
        return template.toString(Charsets.UTF_8)
            .replace("@TV_WIDTH@",(1280*scale).toInt().toString())
            .replace("@TV_HEIGHT@",(720*scale).toInt().toString())
            .replace("@PAD_WIDTH@",kotlin.math.round(854*scale).toInt().toString())
            .replace("@PAD_HEIGHT@",(480*scale).toInt().toString())
            .replace("@SHADOW@",minOf(1.0,scale).toString()).toByteArray(Charsets.UTF_8)
    }

    fun prepareSaves(firmware: File, saves: File, resources: List<CoreFirmware>): File {
        check(saves.isDirectory || saves.mkdirs())
        val content=File(saves,"Cemu/mlc01/sys/title/0005001b/10056000/content")
        for(resource in resources.filter {it.id.startsWith("wiiu-mii-")}) {
            linkImport(File(firmware,resource.filename),File(content,resource.filename),replace=false)
        }
        return saves
    }

    // A replacement in Storage & BIOS takes effect on the next launch. A Wii U system file
    // already installed in the virtual console continues to take precedence.
    private fun linkImport(source: File,destination: File,replace: Boolean) {
        if(!source.isFile || (!replace && destination.isFile))return
        val target=destination.toPath()
        if(Files.isSymbolicLink(target) && Files.readSymbolicLink(target)==source.toPath())return
        val parent=destination.parentFile!!
        check(parent.isDirectory || parent.mkdirs())
        val pending=Files.createTempFile(parent.toPath(),"wiiu-import-",null)
        try {
            Files.delete(pending)
            Files.createSymbolicLink(pending,source.toPath())
            android.system.Os.rename(pending.toString(),destination.absolutePath)
        } finally { Files.deleteIfExists(pending) }
    }

    fun stage(context: Context,uri: Uri,game: String,ext: String,rootUri: String,relative: String,folder: File,
              progress: (String)->Unit,cancelled: ()->Boolean): NativeContent.Staged {
        require(ext in WiiUTitle.formats) {"Select a Wii U disc, RPX, ELF or title.tmd."}
        val parts=if(relative.isBlank())emptyList() else LibraryStorage.parts(relative)
        val installed=ext=="tmd"
        val extracted=ext=="rpx" && parts.dropLast(1).lastOrNull().equals("code",true)
        if(!installed && !extracted)return NativeDiscContent.cartridge(context,uri,game,ext,folder,progress,cancelled,LIMIT,storageKey(game))
        require(parts.isNotEmpty() && rootUri.isNotEmpty()) {"Add the complete Wii U game folder to the library first."}
        var source=RomFolders.open(context,Uri.parse(rootUri))
        val prefix=parts.dropLast(if(extracted)2 else 1)
        for(part in prefix)source=source.findFile(part)?.takeIf {it.isDirectory} ?: error("Reconnect the Wii U game folder.")
        val entry=parts.drop(prefix.size).joinToString("/")
        val target=Files.createTempDirectory(folder.toPath(),"wiiu-").toFile()
        try {
            var total=0L;var count=0
            fun copy(dir: DocumentFile,parent: String,depth: Int) {
                require(depth<=32) {"Wii U game folders are nested too deeply."}
                for(child in dir.listFiles()) {
                    check(!cancelled()) {"Game preparation cancelled."}
                    require(++count<=100000) {"Too many files in this Wii U game."}
                    val name=child.name ?: error("Unnamed Wii U file.")
                    require(LibraryStorage.parts(name).size==1)
                    LibraryStorage.validateChild(context,dir.uri,child.uri,name)
                    val path=if(parent.isEmpty())name else "$parent/$name"
                    if(child.isDirectory) {
                        if(extracted && (depth>0 || name.lowercase(Locale.ROOT) in setOf("code","content","meta")))copy(child,path,depth+1)
                    } else if(WiiUTitle.companions(entry,listOf(path)).isNotEmpty()) {
                        val dest=File(target,path);check(dest.parentFile!!.mkdirs() || dest.parentFile!!.isDirectory)
                        context.contentResolver.openInputStream(child.uri)?.use {input->
                            dest.outputStream().buffered().use {out->
                                val buffer=ByteArray(128*1024)
                                while(true) {
                                    val n=input.read(buffer);if(n<0)break
                                    check(!cancelled()) {"Game preparation cancelled."}
                                    total+=n;require(total<=LIMIT && dest.parentFile!!.usableSpace>128L*1024*1024) {"Insufficient storage for this Wii U game folder."}
                                    out.write(buffer,0,n)
                                    if(total%(32L*1024*1024)<n)progress("Preparing Wii U game · ${total/(1024*1024)} MiB")
                                }
                            }
                        } ?: error("A Wii U game file is unavailable.")
                    }
                }
            }
            copy(source,"",0)
            val boot=File(target,entry);require(boot.isFile && boot.length()>0) {"The Wii U launch file is missing."}
            return NativeContent.Staged(boot.path,byteArrayOf(),storageKey(game),wiiUTree=target)
        }catch(e: Throwable){cleanup(target);throw e}
    }

    fun cleanup(dir: File) {
        require(dir.parentFile?.canonicalFile?.name=="native-content" && dir.canonicalFile==dir.absoluteFile && dir.name.matches(stagingName))
        Files.walkFileTree(dir.toPath(),object: java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun visitFile(file: java.nio.file.Path,attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                Files.delete(file);return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(directory: java.nio.file.Path,error: java.io.IOException?): java.nio.file.FileVisitResult {
                if(error!=null)throw error
                Files.delete(directory);return java.nio.file.FileVisitResult.CONTINUE
            }
        })
    }
}
