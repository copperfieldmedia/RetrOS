package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

internal object Cps2Content {
    // LZMA's decoder needs working memory in addition to a 64 MiB dictionary.
    private const val DECODER_MEMORY_KIB = 68 * 1024
    private fun gameFile(name: String?) = name?.endsWith(".cp2", ignoreCase = true) == true
    private fun input(context: Context, uri: Uri) = requireNotNull(context.contentResolver.openInputStream(uri)) {
        "The CPS-2 game is no longer available."
    }

    private fun <T> seven(context: Context, uri: Uri, block: (SevenZFile) -> T): T {
        val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { stream ->
            if (runCatching { stream.channel.position(0); stream.channel.size() }.isSuccess) {
                return SevenZFile.builder().setSeekableByteChannel(stream.channel).setMaxMemoryLimitKiB(DECODER_MEMORY_KIB).get().use(block)
            }
        }
        // Streaming document providers need a seekable compressed copy to read a 7z header.
        val temporary = File.createTempFile("cps2-", ".7z", context.cacheDir)
        try {
            input(context, uri).use { NativeDiscContent.copy(it, temporary, DingooCps2.MAX_CONTAINER) }
            return SevenZFile.builder().setFile(temporary).setMaxMemoryLimitKiB(DECODER_MEMORY_KIB).get().use(block)
        } finally { temporary.delete() }
    }

    private fun entry(archive: SevenZFile) = archive.entries.asSequence().take(129).toList().let { entries ->
        entries.takeIf { it.size <= 128 }?.singleOrNull { !it.isDirectory }?.takeIf {
            gameFile(it.name) && !it.isAntiItem && it.size in 1..DingooCps2.MAX_CONTAINER
        }
    }

    private fun firstGame(zip: ZipInputStream): Boolean {
        repeat(128) {
            val member = zip.nextEntry ?: return false
            if (!member.isDirectory) return gameFile(member.name) && member.size <= DingooCps2.MAX_CONTAINER
            if (member.size != 0L) return false
        }
        return false
    }

    fun detect(context: Context, uri: Uri, extension: String): Boolean = when (extension) {
        "cp2" -> true
        "zip" -> input(context, uri).use { ZipInputStream(it.buffered()).use(::firstGame) }
        "7z" -> seven(context, uri) { entry(it) != null }
        else -> false
    }

    fun stage(context: Context, uri: Uri, extension: String, gameId: String, parent: File, cancelled: () -> Boolean): NativeContent.Staged {
        require(uri.scheme == "content") { "Open the CPS-2 game from the library." }
        val folder = File.createTempFile(storageKey(gameId).take(24) + "-", ".disc", parent)
        check(folder.delete() && folder.mkdir())
        try {
            fun prepare(stream: InputStream) = DingooCps2.prepare(stream, folder, DingooCps2.catalog(context), cancelled)
            return when (extension) {
                "cp2" -> input(context, uri).use(::prepare)
                "zip" -> input(context, uri).use { source -> ZipInputStream(source.buffered()).use { zip ->
                    require(firstGame(zip)) { "Choose a ZIP containing one Dingoo .cp2 game." }
                    // Enforce a single file without inflating the unused cache to locate the next entry.
                    val staged = File(folder, "wrapped.cp2")
                    NativeDiscContent.copy(zip, staged, DingooCps2.MAX_CONTAINER) { if (cancelled()) throw InterruptedException() }
                    var trailing = 0
                    while (true) {
                        val another = zip.nextEntry ?: break
                        require(++trailing <= 128 && another.isDirectory && another.size == 0L) { "Choose an archive containing one CPS-2 game." }
                    }
                    try { staged.inputStream().use(::prepare) } finally { staged.delete() }
                } }
                "7z" -> seven(context, uri) { archive ->
                    val member = requireNotNull(entry(archive)) { "Choose a 7z containing one Dingoo .cp2 game." }
                    archive.getInputStream(member).use(::prepare)
                }
                else -> error("Unsupported CPS-2 container.")
            }
        } catch (failure: Throwable) {
            NativeDiscContent.cleanup(folder)
            throw failure
        }
    }
}
