package org.retros.console.emulation.runtime

import android.content.Context
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Dingoo CP2 stores the original set ZIP, an optional parent ZIP, then its own display cache. */
internal object DingooCps2 {
    const val MAX_CONTAINER = 160L * 1024 * 1024
    private val setName = Regex("[a-z0-9_]{1,32}")
    private val chipName = Regex("[a-zA-Z0-9_.-]{1,80}")
    data class Chip(val name: String, val size: Long, val crc: Long)
    data class Driver(val name: String, val chips: List<Chip>)
    private data class Member(val zip: ZipFile, val entry: ZipEntry)
    private val magic = byteArrayOf(67, 80, 50, 0)
    @Volatile private var drivers: List<Driver>? = null

    fun catalog(context: Context): List<Driver> = drivers ?: synchronized(this) {
        drivers ?: context.assets.open("cps2-catalog.json").bufferedReader().use { parseCatalog(it.readText()) }
            .also { drivers = it }
    }

    fun parseCatalog(text: String): List<Driver> {
        val rows = JSONObject(text).getJSONArray("sets")
        return List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            val chips = row.getJSONArray(1)
            Driver(row.getString(0).also { require(setName.matches(it)) }, List(chips.length()) { j ->
                val chip = chips.getJSONArray(j)
                Chip(chip.getString(0).also { require(chipName.matches(it) && !it.startsWith('.')) },
                    chip.getLong(1), chip.getString(2).toLong(16))
            })
        }
    }

    fun prepare(input: InputStream, folder: File, catalog: List<Driver>, cancelled: () -> Boolean): NativeContent.Staged {
        val stream = DataInputStream(input.buffered())
        val signature = ByteArray(4).also(stream::readFully)
        require(signature.contentEquals(magic)) { "This file has no Dingoo CPS-2 header." }
        val archives = mutableListOf<ZipFile>()
        val temporary = mutableListOf<File>()
        val members = linkedMapOf<Pair<Long, Long>, Member>()
        val primary = mutableSetOf<Pair<Long, Long>>()
        val labels = linkedSetOf<String>()
        val buffer = ByteArray(64 * 1024)
        var consumed = 4L
        try {
            while (true) {
                val field = ByteArray(256).also(stream::readFully)
                val end = field.indexOf(0)
                require(end in 1..32) { "Invalid CPS-2 section name." }
                val label = String(field, 0, end, Charsets.US_ASCII)
                val length = Integer.reverseBytes(stream.readInt()).toLong() and 0xffffffffL
                consumed += 260 + length
                require(length > 0 && consumed <= MAX_CONTAINER) { "Invalid CPS-2 section length." }
                if (label == "cache") break
                require(setName.matches(label) && labels.add(label) && labels.size <= 4) { "Invalid CPS-2 set list." }
                val file = File(folder, "section-${labels.size}.tmp")
                temporary += file
                file.outputStream().buffered().use { out ->
                    var remaining = length
                    while (remaining > 0) {
                        if (cancelled()) throw InterruptedException("Game preparation cancelled.")
                        val count = minOf(remaining, buffer.size.toLong()).toInt()
                        stream.readFully(buffer, 0, count)
                        out.write(buffer, 0, count)
                        remaining -= count
                    }
                }
                val zip = ZipFile(file)
                archives += zip
                require(zip.size() in 1..256) { "Invalid number of CPS-2 chips." }
                for (entry in zip.entries().asSequence().filterNot { it.isDirectory }) {
                    require(entry.size in 1..(16L shl 20) && entry.crc >= 0) { "Invalid CPS-2 chip size." }
                    val key = entry.crc to entry.size
                    members.putIfAbsent(key, Member(zip, entry))
                    if (labels.size == 1) primary += key
                }
            }
            val declared = labels.firstOrNull() ?: error("The CPS-2 file contains no game chips.")
            val matches = catalog.filter { driver -> driver.chips.all { (it.crc to it.size) in members } }
            val driver = matches.find { it.name == declared } ?: run {
                // A legacy name sometimes describes a different regional revision. Prefer chips in the
                // game section over those found only in the parent, and never guess between editions.
                val parents = labels.drop(1).toSet()
                val ranked = matches.filter { it.name !in parents }
                    .groupBy { d -> d.chips.count { (it.crc to it.size) in primary } }
                ranked.maxByOrNull { it.key }?.takeIf { it.key > 0 }?.value?.singleOrNull()
            } ?: throw IllegalArgumentException("The chips in this CPS-2 file do not identify a complete supported game revision.")
            val hash = MessageDigest.getInstance("SHA-256")
            val target = File(folder, "${driver.name}.zip")
            ZipOutputStream(target.outputStream().buffered()).use { out ->
                for (chip in driver.chips) {
                    val member = members.getValue(chip.crc to chip.size)
                    // Only catalogued chip names are written. Ignore display-cache data and extra ROMs.
                    out.putNextEntry(ZipEntry(chip.name).apply {
                        method = ZipEntry.STORED; size = chip.size; compressedSize = chip.size; crc = chip.crc
                    })
                    var read = 0L
                    val crc = CRC32()
                    member.zip.getInputStream(member.entry).use { data ->
                        while (true) {
                            if (cancelled()) throw InterruptedException("Game preparation cancelled.")
                            val count = data.read(buffer)
                            if (count < 0) break
                            read += count
                            require(read <= chip.size) { "CPS-2 chip exceeds its declared size." }
                            crc.update(buffer, 0, count); hash.update(buffer, 0, count); out.write(buffer, 0, count)
                        }
                    }
                    require(read == chip.size && crc.value == chip.crc) { "The CPS-2 game contains a damaged chip." }
                    out.closeEntry()
                }
            }
            return NativeContent.Staged(target.absolutePath, byteArrayOf(), hash.digest().joinToString("") { "%02x".format(it) }, folder)
        } finally {
            archives.forEach { it.close() }
            temporary.forEach { it.delete() }
        }
    }
}
