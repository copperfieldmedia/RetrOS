package org.retros.console.emulation.runtime

import android.content.Context
import android.util.AtomicFile
import android.view.Surface
import java.io.File

internal object ArmsxNative {
    init { System.loadLibrary("retros_armsx2") }
    external fun surface(surface: Surface?)
    external fun metrics(): DoubleArray
    external fun applyOptions()
    external fun cardAccess(operation: Int)
    external fun preview(): IntArray
    external fun patches(name: ByteArray?, cheats: Boolean, enable: Boolean): ByteArray
}

internal data class Ps2PatchGroup(val name: String,val cheat: Boolean,val automatic: Boolean,val enabled: Boolean)
internal data class Ps2PatchStatus(val game: String,val crc: String,val active: Int,val cheats: Int,val groups: List<Ps2PatchGroup>) {
    companion object {
        fun read(change: Ps2PatchGroup?=null): Ps2PatchStatus? {
            val lines=ArmsxNative.patches(change?.name?.toByteArray(),change?.cheat==true,change?.enabled==false)
                .toString(Charsets.UTF_8).lineSequence().filter {it.isNotEmpty()}.toList()
            val header=lines.firstOrNull()?.split('\t') ?: return null
            val groups=lines.drop(1).map {row ->
                val fields=row.split('\t',limit=4)
                Ps2PatchGroup(fields[3],fields[0]=="1",fields[1]=="1",fields[2]=="1")
            }
            return Ps2PatchStatus(header[0],header[1],header[2].toInt(),header[3].toInt(),groups)
        }
    }
}

internal object ArmsxAssets {
    val biosNames = listOf("ps2-bios.bin", "ps2-bios-alt1.bin", "ps2-bios-alt2.bin")

    fun validateBios(bytes: ByteArray) {
        require(bytes.size == 4 * 1024 * 1024) { "A PS2 BIOS image must be 4 MiB." }
        val header = bytes.toString(Charsets.ISO_8859_1)
        require(listOf("RESET", "ROMVER", "OSDSYS").all { it in header }) { "This file does not contain a PS2 BIOS ROM directory." }
    }

    fun prepare(context: Context, firmware: File): File {
        val system = File(context.filesDir, "native-system/armsx2")
        val root = File(system, "pcsx2")
        val font = File(root, "resources/fonts/Roboto-Regular.ttf")
        require(font.parentFile!!.isDirectory || font.parentFile!!.mkdirs())
        if (!font.isFile || font.length() != FONT_BYTES) {
            context.assets.open("armsx2/Roboto-Regular.ttf").use { SessionStorage.atomic(font, it.readBytes()) }
        }
        val bios = File(root, "bios")
        require(bios.isDirectory || bios.mkdirs())
        for (name in biosNames) {
            val source = File(firmware, name)
            val link = File(bios, name)
            if (source.isFile && !link.exists()) android.system.Os.symlink(source.absolutePath, link.absolutePath)
        }
        return system
    }

    private const val FONT_BYTES = 305608L
}

/** The GS owns the Android window. The shared libretro host supplies audio, input and state identity. */
internal class ArmsxBackend : NativeBackend by JniNativeBackend {
    override val needsInitialSurface = true
    override val fileMemory = true
    private lateinit var cards: File
    private var aspect = "Auto 4:3/3:2"

    override fun create(library: String, system: String, saves: String): Long {
        cards = File(saves, "pcsx2/memcards")
        check(cards.isDirectory || cards.mkdirs()) { "PS2 memory-card storage is unavailable." }
        recoverCards()
        // Register JNI with this ClassLoader before the shared host opens the same engine.
        System.loadLibrary("retros_armsx2")
        return JniNativeBackend.create(library, system, saves)
    }

    override fun option(handle: Long, key: String, value: String) {
        JniNativeBackend.option(handle, key, value)
        if (key == "armsx2_aspect_ratio") aspect = value
        ArmsxNative.applyOptions()
    }

    override fun prepareRestore(handle: Long) {}
    override fun surface(handle: Long, surface: Surface?) = ArmsxNative.surface(surface)
    override fun preview(handle: Long) = ArmsxNative.preview()

    override fun info(handle: Long): DoubleArray {
        val av = JniNativeBackend.info(handle).copyOf(9)
        val engine = ArmsxNative.metrics()
        if (engine[0] > 0 && engine[1] > 0) {
            av[0] = engine[0]
            av[1] = engine[1]
        }
        av[2] = when (aspect) { "16:9" -> 16.0 / 9; "4:3" -> 4.0 / 3; else -> engine[4] }
        av[7] = engine[2]
        av[8] = engine[3]
        return av
    }

    override fun flushFiles(handle: Long) = ArmsxNative.cardAccess(0)
    private val cardNames = listOf("Mcd001.ps2", "Mcd002.ps2")
    private val pending get() = File(cards, "restore.pending")

    override fun saveMemory(handle: Long, type: Int): ByteArray {
        if (type != 0) return byteArrayOf()
        flushFiles(handle)
        return ByteArray(CARD_BYTES * 2).also { result ->
            for ((index, name) in cardNames.withIndex()) {
                val card = File(cards, name)
                require(card.length() == CARD_BYTES.toLong()) { "The PS2 memory card is missing or its size is unsupported." }
                java.io.DataInputStream(card.inputStream()).use { it.readFully(result, index * CARD_BYTES, CARD_BYTES) }
            }
        }
    }

    override fun loadMemory(handle: Long, type: Int, bytes: ByteArray) {
        require(type == 0 && bytes.size == CARD_BYTES * 2) { "This backup must contain two 8 MiB PS2 memory cards." }
        ArmsxNative.cardAccess(1)
        try {
            SessionStorage.atomic(pending, bytes)
            recoverCards()
        } finally { ArmsxNative.cardAccess(2) }
    }

    private fun recoverCards() {
        val journal = AtomicFile(pending)
        if (!pending.exists() && !File(cards, "restore.pending.bak").exists()) return
        val bytes = journal.openRead().use { NativeContent.readBounded(it, CARD_BYTES * 2) }
        require(bytes.size == CARD_BYTES * 2) { "The pending PS2 memory-card restore is incomplete." }
        for ((index, name) in cardNames.withIndex()) {
            SessionStorage.atomic(File(cards, name), bytes.copyOfRange(index * CARD_BYTES, (index + 1) * CARD_BYTES))
        }
        journal.delete()
    }

    private companion object {
        const val CARD_BYTES = 8 * 1024 * 528 * 2
    }
}
