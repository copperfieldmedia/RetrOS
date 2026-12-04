package org.retros.console.emulation.runtime

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal object Ps2PatchArchive {
    private const val MAX_ARCHIVE = 32 * 1024 * 1024
    private const val MAX_PATCH = 2 * 1024 * 1024
    private const val MAX_TOTAL = 64 * 1024 * 1024
    private val filename = Regex("(?i)(?:([a-z0-9-]{1,40})_)?([0-9a-f]{1,8})\\.pnach")

    fun gameFilename(value: String): String {
        val match = requireNotNull(filename.matchEntire(value)) { "Choose a PNACH named for the game serial and CRC, or CRC alone." }
        val serial = match.groupValues[1].uppercase(Locale.ROOT)
        val crc = match.groupValues[2].uppercase(Locale.ROOT).padStart(8,'0')
        return (if (serial.isEmpty()) "" else "${serial}_") + crc + ".pnach"
    }

    fun count(file: File): Int = if (file.isFile) ZipFile(file).use { it.size() } else 0

    fun install(target: File, input: InputStream, onlyIfMissing: Boolean=false, verifySource: ()->Unit={}, checkCancelled: () -> Unit = {}): Int {
        val directory = requireNotNull(target.parentFile)
        require(directory.isDirectory || directory.mkdirs()) { "PS2 patch storage is unavailable." }
        val incoming = File.createTempFile("ps2-incoming-", ".zip", directory)
        try {
            incoming.outputStream().use { output ->
                val buffer = ByteArray(32768)
                var size = 0L
                while (true) {
                    checkCancelled()
                    val n = input.read(buffer)
                    if (n < 0) break
                    size += n
                    require(size <= MAX_ARCHIVE) { "The patch archive exceeds 32 MiB." }
                    output.write(buffer, 0, n)
                }
            }
            verifySource()
            val prepared = File.createTempFile("ps2-verified-", ".zip", directory)
            try {
                val names = mutableSetOf<String>()
                var expanded = 0L
                ZipFile(incoming).use { archive ->
                    require(archive.size() in 1..12000) { "The patch archive must contain between 1 and 12,000 entries." }
                    ZipOutputStream(prepared.outputStream().buffered()).use { output ->
                        for (entry in archive.entries()) {
                            checkCancelled()
                            val path = entry.name
                            require(!path.startsWith('/') && '\\' !in path && ':' !in path && ".." !in path.split('/')) { "The archive contains an unsafe path." }
                            if (entry.isDirectory || !path.endsWith(".pnach", ignoreCase=true)) continue
                            val name = gameFilename(path.substringAfterLast('/'))
                            require(names.add(name)) { "Duplicate patch file for $name." }
                            require(entry.size in 1..MAX_PATCH.toLong()) { "A patch file is empty or exceeds 2 MiB." }
                            expanded += entry.size
                            require(expanded <= MAX_TOTAL) { "The expanded patches exceed 64 MiB." }
                            val bytes = archive.getInputStream(entry).use { NativeContent.readBounded(it, entry.size.toInt()) }
                            require(bytes.size.toLong()==entry.size && CRC32().apply { update(bytes) }.value==entry.crc && 0.toByte() !in bytes) { "Invalid patch data in $name." }
                            output.putNextEntry(ZipEntry(name))
                            output.write(bytes)
                            output.closeEntry()
                        }
                    }
                }
                require(names.isNotEmpty()) { "The archive contains no game patches." }
                FileOutputStream(prepared, true).use { it.fd.sync() }
                checkCancelled()
                synchronized(this) {
                    java.io.RandomAccessFile(File(directory,"patch-archive.lock"),"rw").use { file ->
                        file.channel.lock().use {
                            if(onlyIfMissing && target.isFile)return count(target)
                            Files.move(prepared.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                        }
                    }
                }
                return names.size
            } finally { prepared.delete() }
        } finally { incoming.delete() }
    }
}
