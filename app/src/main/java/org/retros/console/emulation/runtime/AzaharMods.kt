package org.retros.console.emulation.runtime

import android.system.Os
import android.util.AtomicFile
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/** A running game keeps its mounted files until its next launch, even if the user replaces a pack. */
internal class AzaharMods(files: File, gameId: String) {
    private val root = File(File(files, "native-3ds-patches"), storageKey(gameId))
    private val selection = AtomicFile(File(root, "selection.json"))
    data class Pack(val version: String, val label: String, val enabled: Boolean, val title: String)

    fun selected(): Pack? = try {
        val json = selection.openRead().bufferedReader().use { JSONObject(it.readText()) }
        Pack(UUID.fromString(json.getString("version")).toString(), json.getString("label"),
            json.getBoolean("enabled"), json.getString("title"))
    } catch (_: java.io.FileNotFoundException) { null }

    private fun select(pack: Pack) {
        val json = JSONObject().put("version", pack.version).put("label", pack.label)
            .put("enabled", pack.enabled).put("title", pack.title)
        SessionStorage.atomic(selection.baseFile, json.toString().toByteArray())
    }

    private fun <T> locked(action: () -> T): T = synchronized(processLock) {
        check(root.mkdirs() || root.isDirectory)
        java.io.RandomAccessFile(File(root,".lock"),"rw").use { file ->
            file.channel.lock().use { action() }
        }
    }

    fun enable(value: Boolean) = locked { select(requireNotNull(selected()).copy(enabled = value)) }

    fun install(name: String, stream: InputStream): Pack {
        val version = UUID.randomUUID().toString()
        val directory = File(root, ".import-$version")
        check(directory.mkdirs()) { "Patch storage is unavailable." }
        var title = ""
        var count = 0
        var total = 0L
        fun write(path: String, input: InputStream) {
            val parts = NativeDiscContent.safeRelative(path)
            val dest = parts.fold(directory, ::File)
            require(!dest.exists()) { "The pack contains two copies of the same file." }
            dest.parentFile!!.mkdirs()
            val buffer = ByteArray(65536)
            dest.outputStream().buffered().use { out ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 512L * 1024 * 1024) { "Patch packs can be up to 512 MiB." }
                    out.write(buffer, 0, n)
                }
            }
            if (path in codePatches) validateCode(dest)
            count++
        }
        try {
            when (name.substringAfterLast('.', "").lowercase()) {
                "ips" -> write("code.ips", stream)
                "bps" -> write("code.bps", stream)
                "zip" -> ZipInputStream(BufferedInputStream(stream)).use { zip ->
                    var entries = 0
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        require(++entries <= 8192) { "Too many files in this patch pack." }
                        val parts = NativeDiscContent.safeRelative(entry.name.removeSuffix("/"))
                        if (entry.isDirectory) { zip.closeEntry(); continue }
                        val index = parts.indexOfFirst { it in layers } 
                        val start = if (index >= 0) index else parts.lastIndex
                        val relative = parts.drop(start).joinToString("/")
                        val prefix = parts.take(start)
                        val declared = prefix.lastOrNull()?.takeIf { titleId.matches(it) }?.uppercase().orEmpty()
                        require(prefix.isEmpty() || (declared.isNotEmpty() && (prefix.size == 1 || prefix.dropLast(1) == listOf("load","mods")))) {
                            "Use a ZIP rooted at romfs, romfs_ext, exefs or the game's title ID."
                        }
                        require(title.isEmpty() || declared.isEmpty() || title == declared) { "This pack contains multiple game titles." }
                        if (declared.isNotEmpty()) title = declared
                        require(relative in codePatches || (index >= 0 && parts.size > index+1)) { "Unsupported 3DS patch file: ${parts.last()}" }
                        write(relative, zip)
                        zip.closeEntry()
                    }
                }
                else -> error("Choose an IPS, BPS or layered mod ZIP.")
            }
            require(count > 0) { "The patch pack is empty." }
            require(codePatches.count { File(directory,it).isFile } <= 1) { "Choose one executable patch per pack." }
            return locked {
                val committed=File(root,version)
                check(directory.renameTo(committed)) { "Could not commit the patch." }
                Pack(version, name.take(160), true, title).also(::select)
            }
        } catch (failure: Throwable) {
            directory.deleteRecursively()
            throw failure
        }
    }

    fun mount(userDir: File, programId: Long) = locked {
        val pack = selected()
        if (programId == 0L) {
            require(pack?.enabled != true) { "This homebrew has no patchable title ID. Disable its patch on the game page." }
            return@locked
        }
        val id = "%016X".format(java.util.Locale.ROOT, programId)
        val parent = File(userDir, "load/mods")
        val link = File(parent, id)
        val previous = runCatching { File(Os.readlink(link.path)) }.getOrNull()
        val managedRoot = root.parentFile!!.canonicalFile
        val managed = previous?.parentFile?.parentFile?.canonicalFile == managedRoot
        if (pack?.enabled != true) {
            if (managed) java.nio.file.Files.delete(link.toPath())
        } else {
            require(pack.title.isEmpty() || pack.title == id) { "This patch is for ${pack.title}. Disable or replace it on the game page." }
            require(managed || (!link.exists() && previous == null)) { "A manually installed mod already uses this title ID." }
            val target = File(root, pack.version)
            require(target.isDirectory) { "The selected patch files are missing." }
            check(parent.mkdirs() || parent.isDirectory)
            val temp = File(parent, ".retros-${UUID.randomUUID()}")
            Os.symlink(target.absolutePath, temp.path)
            try { Os.rename(temp.path, link.path) } finally { temp.delete() }
        }
        // Old versions can be retired after the previous emulation session has closed.
        root.listFiles()?.filter { it.isDirectory && it.name != pack?.version && runCatching { UUID.fromString(it.name) }.isSuccess }
            ?.forEach { it.deleteRecursively() }
    }

    private fun validateCode(file: File) {
        require(file.length() in 8..(32L*1024*1024)) { "Executable patches must be between 8 bytes and 32 MiB." }
        java.io.RandomAccessFile(file,"r").use { data ->
            if(file.extension=="ips") {
                require(ByteArray(5).also(data::readFully).decodeToString()=="PATCH") { "Invalid IPS header." }
                while(true) {
                    val offset=(data.readUnsignedByte() shl 16) or data.readUnsignedShort()
                    if(offset==0x454f46)break
                    val length=data.readUnsignedShort()
                    if(length==0){require(data.readUnsignedShort()>0) { "Empty IPS run." };data.readUnsignedByte()}
                    else {require(data.filePointer+length<=data.length()-3) { "Incomplete IPS record." };data.seek(data.filePointer+length)}
                }
                require(data.filePointer==data.length()) { "This core accepts IPS patches without a resize trailer." }
            } else {
                require(data.length()>=19 && data.readInt()==0x42505331) { "Invalid BPS header." }
                val crc=java.util.zip.CRC32();val buf=ByteArray(65536)
                data.seek(0)
                while(data.filePointer<data.length()-4) {
                    val count=minOf(buf.size.toLong(),data.length()-4-data.filePointer).toInt()
                    data.readFully(buf,0,count);crc.update(buf,0,count)
                }
                require(Integer.reverseBytes(data.readInt()).toUInt().toLong()==crc.value) { "BPS patch checksum mismatch." }
            }
        }
    }
    companion object {
        private val processLock=Any()
        private val layers = setOf("romfs","romfs_ext","exefs")
        private val titleId = Regex("[0-9A-Fa-f]{16}")
        private val codePatches = setOf("code.ips","code.bps","exefs/code.ips","exefs/code.bps")
    }
}
