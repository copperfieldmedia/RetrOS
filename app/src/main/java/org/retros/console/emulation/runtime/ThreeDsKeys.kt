package org.retros.console.emulation.runtime

import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

/** Only user-imported files supply console keys and title seeds. */
internal class ThreeDsKeys(private val slots: Map<String,ByteArray>,private val seeds: Map<Long,ByteArray>,
                          private val derive: (ByteArray,ByteArray)->ByteArray = { x,y -> ThreeDsNative.normalKey(x,y) }) {
    private fun key(name: String)=slots[name] ?: throw IllegalArgumentException(
        "This game is encrypted. Import your own 3DS aes_keys.txt in Emulation → Storage & BIOS (missing $name).")
    fun common(index: Int): ByteArray {
        require(index in 0..5) { "Unsupported 3DS ticket key index." }
        return derive(key("slot0x3dkeyx"),key("common$index"))
    }
    fun ncchKey(header: ByteArray,secondary: Boolean): ByteArray {
        val flags=header[0x18f].toInt()
        val title=header.i64(0x118,ByteOrder.LITTLE_ENDIAN)
        if(flags and 1!=0) return if ((title ushr 32) and 0x10L!=0L) key("fixedsystemkey") else ByteArray(16)
        val slot=if(!secondary)0x2c else when(header[0x18b].toInt() and 255) {
            0 -> 0x2c; 1 -> 0x25; 10 -> 0x18; 11 -> 0x1b
            else -> error("Unsupported 3DS cartridge encryption method.")
        }
        var y=header.copyOfRange(0,16)
        if(secondary && flags and 0x20!=0) {
            val seed=seeds[title] ?: throw IllegalArgumentException("Import your own seeddb.bin for this game in Emulation → Storage & BIOS.")
            val sha=MessageDigest.getInstance("SHA-256")
            require(sha.digest(seed+header.copyOfRange(0x118,0x120)).copyOf(4).contentEquals(header.copyOfRange(0x114,0x118))) { "The imported 3DS seed does not match this game." }
            y=sha.digest(y+seed).copyOf(16)
        }
        return derive(key("slot0x${slot.toString(16)}keyx"),y)
    }
    companion object {
        private val accepted=Regex("slot0x(2c|25|18|1b|3d)keyx|common[0-5]|fixedsystemkey")
        fun parseKeys(bytes: ByteArray): Map<String,ByteArray> {
            require(bytes.size in 1..1024*1024) { "Choose a 3DS aes_keys.txt file." }
            val map=mutableMapOf<String,ByteArray>()
            for(line in bytes.toString(Charsets.UTF_8).lineSequence()) {
                val entry=line.substringBefore('#').substringBefore(';').trim().split('=',limit=2)
                if(entry.size!=2)continue
                val name=entry[0].trim().lowercase(Locale.ROOT)
                if(!accepted.matches(name))continue
                val value=entry[1].trim()
                require(value.matches(Regex("[0-9a-fA-F]{32}"))) { "A 3DS AES key has the wrong length or format." }
                map[name]=ByteArray(16){value.substring(it*2,it*2+2).toInt(16).toByte()}
            }
            require(map.isNotEmpty()) { "No supported 3DS AES key slots were found in this file." }
            return map
        }
        fun parseSeeds(bytes: ByteArray): Map<Long,ByteArray> {
            require(bytes.size>=16 && bytes.size<=8*1024*1024 && bytes.size.toLong()==16L+32L*bytes.u32(0)) { "Choose a complete 3DS seeddb.bin." }
            return (16 until bytes.size step 32).associate {i->bytes.i64(i,ByteOrder.LITTLE_ENDIAN) to bytes.copyOfRange(i+8,i+24)}
        }
        fun load(directory: File): ThreeDsKeys {
            fun read(name:String)=File(directory,name).takeIf{it.isFile && it.length() in 1..(8L*1024*1024)}?.readBytes()
            return ThreeDsKeys(read("aes_keys.txt")?.let(::parseKeys).orEmpty(),read("seeddb.bin")?.let(::parseSeeds).orEmpty())
        }
    }
}
