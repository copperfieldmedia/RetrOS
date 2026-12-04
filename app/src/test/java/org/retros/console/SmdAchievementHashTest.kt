package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.online.RomAchievements
import java.security.MessageDigest

class SmdAchievementHashTest {
    @Test fun copierBlocksHashAsTheOriginalCartridge() {
        val plain=ByteArray(32768){(it*37).toByte()}
        "SEGA".toByteArray().copyInto(plain,0x100)
        val packed=ByteArray(plain.size+512)
        for(base in plain.indices step 16384)for(i in 0 until 8192){
            packed[512+base+i]=plain[base+2*i+1]
            packed[512+base+8192+i]=plain[base+2*i]
        }
        val expected=MessageDigest.getInstance("MD5").digest(plain).joinToString(""){"%02x".format(it)}
        assertEquals(expected,RomAchievements.smdHash(packed.inputStream()))
        assertNull(RomAchievements.smdHash(packed.copyOf(packed.size-1).inputStream()))
        assertNull(RomAchievements.smdHash(plain.inputStream()))
    }
}
