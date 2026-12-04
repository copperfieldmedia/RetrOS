package org.retros.console.emulation.runtime

import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.security.MessageDigest

/** Check the IVFC hash tree down to the actual game data. A clear superblock
 * alone cannot distinguish a complete plaintext dump from a partially converted one. */
internal object ThreeDsRomFs {
    private fun aligned(value: Long, unit: Int) = (value+unit-1)/unit*unit
    fun verify(file: RandomAccessFile, start: Long, size: Long, protected: Long, progress: ThreeDsProgress) {
        require(size>=0x60) { "The 3DS RomFS header is incomplete." }
        val h=file.bytes(start,0x60)
        require(h.magic(0,"IVFC") && h.u32(4)==0x10000L) { "The 3DS RomFS is not a valid plaintext filesystem." }
        val lengths=LongArray(3){h.i64(0x14+24*it,ByteOrder.LITTLE_ENDIAN)}
        val blocks=IntArray(3){
            val log=h.u32(0x1c+24*it)
            require(log in 5..20) { "Invalid 3DS RomFS block size." }
            1 shl log.toInt()
        }
        val master=h.u32(8)
        require(fits3ds(0x60,master,protected) && lengths.all {it in 1..size}) { "Invalid 3DS RomFS dimensions." }
        val offsets=LongArray(3)
        offsets[2]=aligned(0x60+master,blocks[2])
        offsets[0]=aligned(offsets[2]+lengths[2],blocks[0])
        offsets[1]=aligned(offsets[0]+lengths[0],blocks[1])
        val digest=MessageDigest.getInstance("SHA-256")
        for(i in 0..2) {
            val parent=if(i==0)0x60L else offsets[i-1]
            val available=if(i==0)master else lengths[i-1]
            val blocksCount=(lengths[i]+blocks[i]-1)/blocks[i]
            require(fits3ds(offsets[i],lengths[i],size) && blocksCount*32<=available) { "Invalid 3DS RomFS hash table." }
            // Read a run of data blocks and their expected hashes together to avoid seeking per block.
            val run=maxOf(1, (512*1024)/blocks[i])
            val data=ByteArray(run*blocks[i]);val hashes=ByteArray(run*32);val actual=ByteArray(32)
            var index=0L
            while(index<blocksCount) {
                val n=minOf(run.toLong(),blocksCount-index).toInt()
                val bytes=minOf(n.toLong()*blocks[i],lengths[i]-index*blocks[i]).toInt()
                file.seek(start+parent+index*32);file.readFully(hashes,0,n*32)
                file.seek(start+offsets[i]+index*blocks[i]);file.readFully(data,0,bytes)
                if(bytes<n*blocks[i])data.fill(0,bytes,n*blocks[i])
                for(j in 0 until n) {
                    digest.update(data,j*blocks[i],blocks[i]);digest.digest(actual,0,32)
                    require((0 until 32).all {actual[it]==hashes[j*32+it]}) { "The 3DS RomFS data failed verification. Check the backup and keys." }
                }
                index+=n;progress(bytes.toLong())
            }
        }
    }
}
