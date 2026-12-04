package org.retros.console.emulation.runtime

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal fun ByteArray.u32(offset: Int, order: ByteOrder = ByteOrder.LITTLE_ENDIAN): Long =
    ByteBuffer.wrap(this, offset, 4).order(order).int.toLong() and 0xffffffffL
internal fun ByteArray.u16(offset: Int, order: ByteOrder = ByteOrder.LITTLE_ENDIAN): Int =
    ByteBuffer.wrap(this, offset, 2).order(order).short.toInt() and 0xffff
internal fun ByteArray.i64(offset: Int, order: ByteOrder): Long = ByteBuffer.wrap(this, offset, 8).order(order).long
internal fun ByteArray.magic(offset: Int, text: String) = text.indices.all { this[offset + it].toInt() == text[it].code }
internal fun RandomAccessFile.bytes(offset: Long, count: Int) = ByteArray(count).also { seek(offset); readFully(it) }
internal fun fits3ds(start: Long, length: Long, total: Long) = start >= 0 && length >= 0 && start <= total && length <= total - start
internal typealias ThreeDsProgress = (Long) -> Unit

/** NCSD is a cartridge container. Azahar can boot its executable NCCH directly as a CXI. */
internal class ThreeDsImage private constructor(val offset: Long, val length: Long, val header: ByteArray, val unit: Long) {
    val flags = header[0x18f].toInt() and 255
    val markedPlain = flags and 4 != 0
    val titleId = header.i64(0x118, ByteOrder.LITTLE_ENDIAN)
    private val version = header.u16(0x112)
    private data class Region(val id: Int, val start: Long, val size: Long, val protected: Long, val hash: ByteArray)
    private val extended = header.u32(0x180)
    private val regions = listOf(
        Region(1, 512, if (extended == 0L) 0 else 2048, extended, header.copyOfRange(0x160, 0x180)),
        region(2, 0x1a0, 0x1c0), region(3, 0x1b0, 0x1e0)
    ).filter { it.size > 0 }
    private fun region(id: Int, fields: Int, hash: Int) = Region(id, header.u32(fields)*unit,
        header.u32(fields+4)*unit, header.u32(fields+8)*unit, header.copyOfRange(hash,hash+32))
    private fun checkLayout() {
        require(extended in listOf(0L, 1024L, 2048L) && regions.all {
            it.start >= 512 && fits3ds(it.start,it.size,length) && it.protected in 1..it.size
        } && regions.sortedBy { it.start }.zipWithNext().all { (a,b) -> a.start+a.size <= b.start }) { "Invalid 3DS section layout." }
    }
    private fun matches(file: RandomAccessFile, base: Long, region: Region, check: ThreeDsProgress) =
        hashRegion(file, base+region.start, region.protected, check).contentEquals(region.hash)

    /** Only a private, unpublished partition copy reaches this method. Verify its contents
     * independently of the crypto flag before allowing the upstream flag finalizer to run. */
    fun prepare(file: RandomAccessFile, keys: () -> ThreeDsKeys, check: ThreeDsProgress) {
        checkLayout()
        require(regions.any { it.id == 2 } && extended != 0L) { "This 3DS content is not a playable application." }
        val missing = regions.filterNot { matches(file, 0, it, check) }
        if (missing.isNotEmpty()) {
            require(!markedPlain) { "The 3DS game data does not match its header. Check the original backup." }
            val primary by lazy { keys().ncchKey(header, false) }
            val secondary by lazy { keys().ncchKey(header, true) }
            for (r in missing) {
                when (r.id) {
                    1 -> crypt(file,r,0,r.size,primary,check)
                    2 -> {
                        crypt(file,r,0,512,primary,check)
                        val entries = executableFiles(file,r)
                        var position=512L
                        for (entry in entries) {
                            crypt(file,r,position,entry.start-position,primary,check)
                            val key=if (entry.name=="icon" || entry.name=="banner") primary else secondary
                            val end=(entry.start+entry.size+511) and -512L
                            require(end<=r.size) { "Invalid 3DS executable padding." }
                            crypt(file,r,entry.start,end-entry.start,key,check)
                            position=end
                        }
                        crypt(file,r,position,r.size-position,primary,check)
                    }
                    3 -> crypt(file,r,0,r.size,secondary,check)
                }
                require(matches(file,0,r,check)) { "The imported 3DS keys did not verify this game, or its backup is damaged." }
            }
        }
        val exe=regions.single {it.id==2}
        for (entry in executableFiles(file,exe)) {
            require(hashRegion(file,exe.start+entry.start,entry.size,check).contentEquals(entry.hash)) {
                "The 3DS executable failed its integrity check. Check the original backup and keys."
            }
        }
        regions.find {it.id==3}?.let { ThreeDsRomFs.verify(file,it.start,it.size,it.protected,check) }
    }
    private data class Entry(val name: String,val start: Long,val size: Long,val hash: ByteArray)
    private fun executableFiles(file: RandomAccessFile, r: Region): List<Entry> {
        val data=file.bytes(r.start,512)
        val entries=(0 until 10).mapNotNull { i ->
            val pos=i*16; val size=data.u32(pos+12)
            if(size==0L) return@mapNotNull null
            val name=data.copyOfRange(pos,pos+8).toString(Charsets.US_ASCII).trimEnd('\u0000')
            val start=512+data.u32(pos+8)
            require(name.isNotEmpty() && start%512==0L && fits3ds(start,size,r.size)) { "Invalid 3DS executable table. Check the backup or its keys." }
            Entry(name,start,size,data.copyOfRange(0x1e0-i*32,0x200-i*32))
        }.sortedBy {it.start}
        require(entries.isNotEmpty() && entries.zipWithNext().all {(a,b)->a.start+a.size<=b.start}) { "Invalid 3DS executable table." }
        return entries
    }
    private fun crypt(file: RandomAccessFile, r: Region, at: Long, count: Long, key: ByteArray, check: ThreeDsProgress) {
        if(count==0L)return
        require(at%16==0L && fits3ds(at,count,r.size))
        val iv=ByteArray(16)
        if(version==1) {
            header.copyInto(iv,0,0x108,0x110)
            ByteBuffer.wrap(iv).putLong(8,r.start)
        } else {
            for(i in 0..7)iv[i]=header[0x10f-i]
            iv[8]=r.id.toByte()
        }
        val counter=ByteBuffer.wrap(iv);counter.putLong(8,counter.getLong(8)+at/16)
        val cipher=Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),IvParameterSpec(iv))
        val input=ByteArray(256*1024);val output=ByteArray(input.size+16)
        var handled=0L
        while(handled<count) {
            val size=minOf(input.size.toLong(),count-handled).toInt();val pos=r.start+at+handled
            file.seek(pos);file.readFully(input,0,size)
            val written=if(handled+size==count)cipher.doFinal(input,0,size,output,0) else cipher.update(input,0,size,output,0)
            kotlin.check(written==size);file.seek(pos);file.write(output,0,written)
            handled+=size;check(size.toLong())
        }
    }
    companion object {
        fun inspect(file: RandomAccessFile, at: Long=0, available: Long=file.length()): ThreeDsImage? {
            if(available<512 || !fits3ds(at,available,file.length()))return null
            var base=at;var bound=available;var h=file.bytes(at,512)
            if(h.magic(0x100,"NCSD")) {
                val start=h.u32(0x120)*512;bound=h.u32(0x124)*512
                require(start>=512 && bound>=512 && fits3ds(start,bound,available)) { "The 3DS cartridge is incomplete." }
                base+=start;h=file.bytes(base,512)
            }
            if(!h.magic(0x100,"NCCH"))return null
            val ver=h.u16(0x112);val shift=h[0x18e].toInt() and 255
            require(ver in 0..2 && shift<=8) { "Unsupported 3DS cartridge format." }
            val u=if(ver==1)1L else 512L shl shift
            val len=h.u32(0x104)*u
            require(len in 512..bound && len<=NativeDiscContent.MAX_DISC_BYTES) { "The 3DS executable is incomplete." }
            return ThreeDsImage(base,len,h,u)
        }
        fun hashRegion(file: RandomAccessFile,start: Long,count: Long,check: ThreeDsProgress): ByteArray {
            val digest=MessageDigest.getInstance("SHA-256")
            readRegion(file,start,count,check) { b,n -> digest.update(b,0,n) }
            return digest.digest()
        }
        fun readRegion(file: RandomAccessFile,start: Long,count: Long,check: ThreeDsProgress,consume:(ByteArray,Int)->Unit) {
            require(fits3ds(start,count,file.length())) { "The 3DS backup is incomplete." }
            file.seek(start);val buffer=ByteArray(minOf(256*1024L,count).toInt().coerceAtLeast(1));var left=count
            while(left>0) {
                val n=minOf(left,buffer.size.toLong()).toInt();file.readFully(buffer,0,n);consume(buffer,n);left-=n;check(n.toLong())
            }
        }
    }
}
