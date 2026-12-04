package org.retros.console.emulation.runtime

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.retros.console.emulation.catalog.CoreFirmware
import org.retros.console.library.LibraryStorage
import java.io.File
import java.io.InputStream
import java.util.Locale

/** Copies recognised files from a user-granted folder into the same slots used by the native cores. */
internal object NativeFirmwareFiles {
    private const val limit = 8 * 1024 * 1024
    private val ps2DumpName = Regex("(?:scph|ps2)[a-z0-9 _.-]*\\.(?:bin|rom)")

    data class Result(val added: Int, val kept: Int, val failed: List<String>) {
        val message: String get() = if (added == 0 && kept == 0 && failed.isEmpty()) "No recognised BIOS or patch files found."
            else buildList {
                add("$added added")
                if (kept > 0) add("$kept already configured")
                if (failed.isNotEmpty()) add("${failed.size} could not be imported")
            }.joinToString(" · ")
    }

    suspend fun importFolder(context: Context, folder: DocumentFile): Result {
        val entries = LibraryStorage.inventory(context, folder, includeFirmwareFolders = true)
        val task = currentCoroutineContext()
        return importFiles(context, entries, { context.contentResolver.openInputStream(it) }) { task.ensureActive() }
    }

    internal fun importFiles(context: Context, entries: List<LibraryStorage.Entry>, open: (Uri) -> InputStream?, checkActive: () -> Unit): Result {
        if (entries.isEmpty()) return Result(0, 0, emptyList())
        NativeSupplies.prepare(context)
        val directory = File(context.filesDir, "native-firmware")
        val specs = NativeRuntime.manifest(context).cores.flatMap { it.firmware }.associateBy { it.filename.lowercase(Locale.ROOT) }
        val failures = mutableListOf<String>()
        var added = 0
        var kept = 0
        // Fill explicitly named slots before assigning regional PS2 dumps to free slots.
        fun name(entry: LibraryStorage.Entry) = entry.path.substringAfterLast('/').lowercase(Locale.ROOT)
        val ordered = entries.sortedWith(compareBy({ name(it) !in specs }, { name(it) != "scph39001.bin" }, { it.path.lowercase(Locale.ROOT) }))
        for (entry in ordered) {
            checkActive()
            val filename = name(entry)
            val spec = specs[filename]
            val alias = spec == null && ps2DumpName.matches(filename) && (entry.size <= 0 || entry.size == 4194304L)
            if (filename.endsWith(".keys") || (spec == null && !alias && filename != "patches.zip")) continue
            try {
                fun source() = requireNotNull(open(entry.uri)) { "The selected file could not be read." }
                val installed = if (filename == "patches.zip") {
                    val target = NativeSupplies.patchFile(context)
                    if (target.isFile) false else {
                        source().use { Ps2PatchArchive.install(target, it, onlyIfMissing = true, checkCancelled = checkActive) }
                        true
                    }
                } else if (spec != null && File(directory, spec.filename).exists()) {
                    false
                } else {
                    val bytes = source().use { NativeContent.readBounded(it, limit) }
                    checkActive()
                    installMissing(directory, spec, bytes, specs)
                }
                if (installed) added++ else kept++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failures += entry.path
            }
        }
        return Result(added, kept, failures)
    }

    @Synchronized private fun installMissing(directory: File, known: CoreFirmware?, bytes: ByteArray, specs: Map<String, CoreFirmware>): Boolean {
        val target = known ?: run {
            ArmsxAssets.validateBios(bytes)
            val slots = ArmsxAssets.biosNames.map { File(directory, it) }
            if (slots.any { it.isFile && it.length() == bytes.size.toLong() && it.readBytes().contentEquals(bytes) }) return false
            val available = slots.firstOrNull { !it.exists() } ?: return false
            specs.getValue(available.name)
        }
        if (File(directory, target.filename).exists()) return false
        store(directory, target, bytes)
        return true
    }

    fun replace(directory: File, expected: CoreFirmware, input: InputStream): Long {
        val bytes = NativeContent.readBounded(input, limit)
        synchronized(this) { store(directory, expected, bytes) }
        return bytes.size.toLong()
    }

    private fun store(directory: File, expected: CoreFirmware, bytes: ByteArray) {
        require(expected.filename.matches(Regex("[A-Za-z0-9][A-Za-z0-9._ ()-]{0,127}"))) { "Invalid firmware filename." }
        require(bytes.isNotEmpty()) { "The firmware file is empty." }
        require(expected.sizeBytes == null || bytes.size == expected.sizeBytes) { "This firmware must contain exactly ${expected.sizeBytes} bytes." }
        if (expected.id == "ds-firmware") require(bytes.size in setOf(131072, 262144, 524288)) { "Choose a 128, 256 or 512 KiB DS firmware image." }
        if (expected.id == "3ds-aes-keys") ThreeDsKeys.parseKeys(bytes)
        if (expected.id == "3ds-title-seeds") ThreeDsKeys.parseSeeds(bytes)
        if (expected.id == "wiiu-disc-keys") require(bytes.toString(Charsets.UTF_8).lineSequence().any {
            it.substringBefore('#').substringBefore(';').filterNot {c->c in " \t-_"}.matches(Regex("[0-9A-Fa-f]{32}"))
        }) { "Choose your Cemu disc-key file. It needs at least one 32-digit hexadecimal disc key." }
        if (expected.filename in ArmsxAssets.biosNames) ArmsxAssets.validateBios(bytes)
        if (expected.sha256 != null) require(expected.acceptsHash(digest(bytes))) { "The firmware checksum does not match this core's requirement." }
        require(directory.isDirectory || directory.mkdirs()) { "Firmware storage is unavailable." }
        val target = File(directory, expected.filename)
        require(target.canonicalFile.parentFile == directory.canonicalFile) { "Firmware destination is outside private storage." }
        SessionStorage.atomic(target, bytes)
    }
}
