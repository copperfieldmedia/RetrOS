package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.retros.console.library.ArcadeCatalog
import org.retros.console.library.RomFolders
import java.io.File

/** MAME identifies sets by basename and must receive the original ZIP, not one extracted chip. */
internal object NativeArcadeContent {
    fun stage(context: Context,uri: Uri,gameId: String,rootUri: String,relativePath: String,folder: File): NativeContent.Staged {
        require(uri.scheme=="content" && rootUri.startsWith("content://")) {"Choose an arcade set from a granted game folder."}
        val parts=NativeDiscContent.safeRelative(relativePath)
        val extension=parts.last().substringAfterLast('.').lowercase(java.util.Locale.ROOT)
        require(extension in setOf("zip","7z")) {"Choose a ZIP or 7z arcade ROM set."}
        val catalog=ArcadeCatalog.load(context)
        var parent=RomFolders.open(context,Uri.parse(rootUri))
        for(name in parts.dropLast(1))parent=requireNotNull(RomFolders.child(context,parent,name)).also {require(it.isDirectory)}
        val selected=requireNotNull(RomFolders.child(context,parent,parts.last())) {"The arcade set is no longer available."}
        require(selected.uri==uri) {"The arcade set moved. Rescan the source."}
        val seed=File.createTempFile(storageKey(gameId).take(24)+"-",".disc",folder)
        check(seed.delete() && seed.mkdir())
        try {
            var total=0L;val identity=mutableListOf<String>()
            fun copy(name: String,suffix: String,input: java.io.InputStream) {
                input.use {stream->val result=NativeDiscContent.copy(stream,File(seed,"$name.$suffix"),minOf(512L*1024*1024,2L*1024*1024*1024-total));total+=result.first;identity+="$name:${result.second}"}
            }
            copy("content",extension,context.contentResolver.openInputStream(uri) ?: error("The arcade set is unavailable."))
            val staged=File(seed,"content.$extension")
            val set=catalog.find(parts.last()) ?: (if(extension=="zip")java.util.zip.ZipFile(staged).use {zip->
                require(zip.size() in 1..2048) {"Arcade archive has too many entries."}
                catalog.identify(zip.entries().asSequence().filter {!it.isDirectory && it.crc>=0}.map {"%08x".format(it.crc)}.toSet())
            } else catalog.identify(NativeCore.arcadeChecksums("libretros_arcade.so",staged.path).map {"%08x".format(it)}.toSet()))
                ?: throw IllegalArgumentException("This archive does not match a bundled MAME ROM set. For a Dingoo .cp2 game, rescan its folder and choose the built-in CPS-2 core.")
            require(!set.bios) {"This file is arcade firmware. Choose a game instead."}
            check(staged.renameTo(File(seed,"${set.name}.$extension")))
            identity[0]=identity[0].replaceFirst("content:","${set.name}:")
            for(dependency in catalog.dependencies(set)) {
                val companion=RomFolders.child(context,parent,"${dependency.name}.zip") ?: RomFolders.child(context,parent,"${dependency.name}.7z")
                val firmware=File(context.filesDir,"native-firmware/${dependency.name}.zip")
                when {
                    companion!=null->{require(companion.isFile);copy(dependency.name,companion.name!!.substringAfterLast('.').lowercase(),context.contentResolver.openInputStream(companion.uri) ?: error("Arcade parent set is unavailable."))}
                    firmware.isFile->copy(dependency.name,"zip",firmware.inputStream())
                    // Fully merged/non-merged sets can contain the parent chips already.
                    else->Unit
                }
            }
            return NativeContent.Staged(File(seed,"${set.name}.$extension").path,byteArrayOf(),digest(identity.sorted().joinToString("\n").toByteArray()),seed)
        }catch(error: Throwable){NativeDiscContent.cleanup(seed);throw error}
    }
}
