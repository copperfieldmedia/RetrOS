package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class ThreeDsPreparationTest {
    @get:Rule val tmp=TemporaryFolder()
    private val title=0x0004000012345600L
    private fun sha(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b)
    private fun ByteArray.le()=ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteArray.be()=ByteBuffer.wrap(this).order(ByteOrder.BIG_ENDIAN)
    private val empty=ThreeDsKeys(emptyMap(),emptyMap())
    private fun image():ByteArray {
        val b=ByteArray(0x1800)
        for(i in 0..15)b[i]=(i+7).toByte()
        "NCCH".toByteArray().copyInto(b,0x100)
        b.le().apply {
            putInt(0x104,12);putLong(0x108,title);putLong(0x118,title);putShort(0x112,2)
            putInt(0x180,0x400);putInt(0x1a0,5);putInt(0x1a4,3);putInt(0x1a8,1)
            putInt(0x1b0,8);putInt(0x1b4,4);putInt(0x1b8,1)
        }
        for(i in 0x200 until 0xa00)b[i]=(i*17).toByte()
        val exe=0xa00
        for((i,name) in listOf(".code","icon").withIndex()) {
            val size=117+i
            name.toByteArray().copyInto(b,exe+16*i)
            b.le().putInt(exe+16*i+8,512*i).putInt(exe+16*i+12,size)
            val start=exe+512+512*i
            for(j in 0 until size)b[start+j]=(j*13+i).toByte()
            sha(b.copyOfRange(start,start+size)).copyInto(b,exe+0x1e0-i*32)
        }
        val rom=0x1000
        "IVFC".toByteArray().copyInto(b,rom);b.le().putInt(rom+4,0x10000).putInt(rom+8,32)
        for(i in 0..2)b.le().putLong(rom+0x14+24*i,if(i==2)273L else 32L).putInt(rom+0x1c+24*i,9)
        for(i in 0 until 273)b[rom+512+i]=(i+42).toByte()
        for((from,to) in listOf(512 to 1536,1536 to 1024,1024 to 96))
            sha(b.copyOfRange(rom+from,rom+from+512)).copyInto(b,rom+to)
        sha(b.copyOfRange(512,1536)).copyInto(b,0x160)
        sha(b.copyOfRange(exe,exe+512)).copyInto(b,0x1c0)
        sha(b.copyOfRange(rom,rom+512)).copyInto(b,0x1e0)
        return b
    }
    private fun prepare(src:ByteArray,keys:ThreeDsKeys=empty):ByteArray {
        val file=tmp.newFile();file.writeBytes(src)
        RandomAccessFile(file,"rw").use{requireNotNull(ThreeDsImage.inspect(it)).prepare(it,{keys}){}}
        return file.readBytes()
    }
    @Test fun staleFlagNeedsNoKeysAndEveryPartOfThePayloadIsChecked() {
        val plain=image();assertArrayEquals(plain,prepare(plain))
        for(offset in listOf(0xc10,0x1210,0x1610)) {
            val broken=plain.clone();broken[offset]=(broken[offset].toInt() xor 1).toByte()
            assertTrue(runCatching{prepare(broken)}.isFailure)
        }
    }
    @Test fun encryptedAndSeededMixedKeySectionsUseTheOwnersSlots() {
        val plain=image()
        val seed=ByteArray(16){(90+it).toByte()}
        plain[0x18b]=1;plain[0x18f]=0x20
        sha(seed+plain.copyOfRange(0x118,0x120)).copyInto(plain,0x114,0,4)
        val x0=ByteArray(16){4};val x1=ByteArray(16){9}
        val mix={x:ByteArray,y:ByteArray->ByteArray(16){(x[it].toInt() xor y[it].toInt()).toByte()}}
        val keys=ThreeDsKeys(mapOf("slot0x2ckeyx" to x0,"slot0x25keyx" to x1),mapOf(title to seed),mix)
        val y=plain.copyOf(16);val k0=mix(x0,y);val k1=mix(x1,sha(y+seed).copyOf(16))
        val encrypted=plain.clone()
        fun crypt(section:Int,origin:Int,at:Int,n:Int,k:ByteArray) {
            val iv=ByteBuffer.allocate(16).putLong(title).putLong((section.toLong() shl 56)+(at-origin)/16L).array()
            val c=Cipher.getInstance("AES/CTR/NoPadding");c.init(Cipher.ENCRYPT_MODE,SecretKeySpec(k,"AES"),IvParameterSpec(iv))
            c.doFinal(plain,at,n).copyInto(encrypted,at)
        }
        crypt(1,512,512,2048,k0);crypt(2,0xa00,0xa00,512,k0)
        crypt(2,0xa00,0xc00,512,k1);crypt(2,0xa00,0xe00,512,k0);crypt(3,0x1000,0x1000,2048,k1)
        assertTrue(runCatching{prepare(encrypted)}.isFailure)
        assertTrue(runCatching{prepare(encrypted,ThreeDsKeys(mapOf("slot0x2ckeyx" to x0),emptyMap(),mix))}.isFailure)
        assertArrayEquals(plain,prepare(encrypted,keys))
    }
    private fun cia(payload:ByteArray,titleId:Long=title,outer:Boolean=false):ByteArray {
        val tik=0x2040;val tmd=0x2300;val content=0x2e40
        val data=ByteArray(content+payload.size);val b=data.le()
        b.putInt(0,0x2020).putInt(12,0x2c0).putInt(16,0xb08+0x30).putLong(24,payload.size.toLong())
        data[0x20]=0x80.toByte();data.be().putInt(tik,0x10004).putInt(tmd,0x10004)
        val body=tmd+0x140;data.be().putLong(body+0x4c,titleId).putShort(body+0x9e,1)
        val rec=body+0x9c4;data.be().putLong(rec+8,payload.size.toLong())
        sha(payload).copyInto(data,rec+16)
        if(outer) {
            val titleKey=ByteArray(16){(it*3+1).toByte()};val common=ByteArray(16){42}
            fun encrypt(input:ByteArray,key:ByteArray,iv:ByteArray):ByteArray=Cipher.getInstance("AES/CBC/NoPadding").run{
                init(Cipher.ENCRYPT_MODE,SecretKeySpec(key,"AES"),IvParameterSpec(iv));doFinal(input)
            }
            val tb=tik+0x140;data.be().putLong(tb+0x9c,titleId).putShort(rec+6,1)
            encrypt(titleKey,common,ByteBuffer.allocate(16).putLong(titleId).array()).copyInto(data,tb+0x7f)
            encrypt(payload,titleKey,ByteArray(16)).copyInto(data,content)
        } else payload.copyInto(data,content)
        return data
    }
    @Test fun ciaBootIndexTicketAndMetadataAreEnforced() {
        val plain=image()
        val keys=ThreeDsKeys(mapOf("slot0x3dkeyx" to ByteArray(16){42},"common0" to ByteArray(16)),emptyMap()){x,_->x}
        fun unpack(data:ByteArray):ByteArray {
            val source=tmp.newFile().apply{writeBytes(data)};val output=tmp.newFile()
            RandomAccessFile(source,"r").use {f->ThreeDsPackage.read(f).extract(f,output,{keys}){}}
            return output.readBytes()
        }
        assertArrayEquals(plain,unpack(cia(plain)))
        assertArrayEquals(plain,unpack(cia(plain,outer=true)))
        assertTrue(runCatching{unpack(cia(plain,0x0004000e12345600L))}.isFailure)
        assertTrue(runCatching{unpack(cia(plain).apply{this[lastIndex]=1})}.isFailure)
        assertTrue(runCatching{unpack(cia(plain,outer=true).apply{this[0x2040+0x140+0x98]=1})}.isFailure)
        assertTrue(runCatching{unpack(cia(plain).apply{this[0x20]=0})}.isFailure)
    }
}
