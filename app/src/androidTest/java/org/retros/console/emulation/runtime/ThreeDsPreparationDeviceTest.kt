package org.retros.console.emulation.runtime

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThreeDsPreparationDeviceTest {
    @Test fun importedTestKeysUseThePackagedNativeKeyGenerator() {
        // Public test inputs: the sixteen consecutive bytes 0..15 and 16..31.
        val data = "slot0x2CKeyX=000102030405060708090A0B0C0D0E0F".toByteArray()
        val keys = ThreeDsKeys(ThreeDsKeys.parseKeys(data), emptyMap())
        val header = ByteArray(512)
        for (index in 0..15) header[index] = (16 + index).toByte()
        val expected = "09c4bdce56980781e4e4ff89099d4162".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(expected, keys.ncchKey(header, secondary = false))
        assertArrayEquals(expected, keys.ncchKey(header, secondary = true))
    }
}
