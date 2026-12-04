package org.retros.console.emulation.runtime

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Read the boot content from a base-game CIA. Nothing is installed into the emulated NAND. */
internal class ThreeDsPackage private constructor(val title: Long, val size: Long, private val offset: Long,
    private val index: Int, private val hash: ByteArray, private val ticket: ByteArray?) {
    fun extract(input: RandomAccessFile, target: File, keys: () -> ThreeDsKeys, progress: ThreeDsProgress) {
        val aes=ticket?.let { t ->
            require(t.i64(0x9c,ByteOrder.BIG_ENDIAN)==title) { "The CIA ticket belongs to a different title." }
            require(t.u32(0x98,ByteOrder.BIG_ENDIAN)==0L) { "This ticket is console-specific. Export a decrypted backup from the owning 3DS." }
            val titleIv=ByteBuffer.allocate(16).putLong(title).array()
            val key=cbc(keys().common(t[0xb1].toInt() and 255),titleIv).doFinal(t,0x7f,16)
            cbc(key,ByteBuffer.allocate(16).putShort(index.toShort()).array())
        }
        val digest=MessageDigest.getInstance("SHA-256")
        target.outputStream().buffered().use { output ->
            ThreeDsImage.readRegion(input,offset,size,progress) { bytes,n ->
                if(aes==null) {output.write(bytes,0,n);digest.update(bytes,0,n)}
                else aes.update(bytes,0,n)?.let {output.write(it);digest.update(it)}
            }
            aes?.doFinal()?.let {output.write(it);digest.update(it)}
        }
        require(digest.digest().contentEquals(hash)) { "The CIA boot content failed its title-metadata checksum. Check the backup and its keys." }
    }
    companion object {
        private val big=ByteOrder.BIG_ENDIAN
        private fun cbc(key: ByteArray,iv: ByteArray)=Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),IvParameterSpec(iv))
        }
        private fun sigSize(value: Long)=when(value) {
            0x10000L,0x10003L->0x240;0x10001L,0x10004L->0x140;0x10002L,0x10005L->0x80
            else->error("Unrecognised 3DS package signature format.")
        }
        private fun align64(n: Long)=(n+63) and -64L
        fun read(input: RandomAccessFile): ThreeDsPackage {
            val total=input.length();require(total>=0x2020) { "Incomplete CIA header." }
            val h=input.bytes(0,0x2020)
            require(h.u32(0)==0x2020L) { "Invalid CIA header." }
            val ticketAt=align64(align64(0x2020)+h.u32(8))
            val ticketLen=h.u32(12);val tmdAt=align64(ticketAt+ticketLen)
            val tmdLen=h.u32(16);val contentAt=align64(tmdAt+tmdLen);val contentLen=h.i64(24,ByteOrder.LITTLE_ENDIAN)
            require(tmdLen>=4 && fits3ds(tmdAt,tmdLen,total) && fits3ds(contentAt,contentLen,total)) { "The CIA is incomplete." }
            val prefix=sigSize(input.bytes(tmdAt,4).u32(0,big))
            require(prefix+0x9c4<=tmdLen) { "Incomplete 3DS title metadata." }
            val tmd=input.bytes(tmdAt+prefix,0xc4)
            val title=tmd.i64(0x4c,big);val category=title ushr 32
            require(category==0x00040000L || category==0x00040002L) { "Choose a base game. 3DS updates, DLC and system packages cannot be launched on their own." }
            val count=tmd.u16(0x9e,big);val boot=tmd.u16(0xa0,big)
            require(count in 1..65535 && prefix+0x9c4+48L*count<=tmdLen) { "Invalid CIA content table." }
            val records=input.bytes(tmdAt+prefix+0x9c4,count*48)
            var position=0L;var found:ThreeDsPackage?=null
            for(i in 0 until count) {
                val rec=i*48;val index=records.u16(rec+4,big)
                if(h[0x20+index/8].toInt() and (0x80 ushr (index%8))==0)continue
                val size=records.i64(rec+8,big)
                require(size>0 && fits3ds(position,size,contentLen)) { "Invalid CIA content dimensions." }
                if(index==boot) {
                    require(found==null && size<=NativeDiscContent.MAX_DISC_BYTES) { "Invalid CIA boot content." }
                    val encrypted=records.u16(rec+6,big) and 1!=0
                    val ticket=if(encrypted) {
                        require(ticketLen>=4 && size%16==0L) { "The encrypted CIA is missing its ticket or a complete content block." }
                        val tp=sigSize(input.bytes(ticketAt,4).u32(0,big))
                        require(tp+0xb2<=ticketLen) { "The CIA ticket is incomplete." }
                        input.bytes(ticketAt+tp,0xb2)
                    } else null
                    found=ThreeDsPackage(title,size,contentAt+position,index,records.copyOfRange(rec+16,rec+48),ticket)
                }
                position+=(size+15) and -16L
            }
            return requireNotNull(found) { "The CIA does not contain its bootable game." }
        }
    }
}
