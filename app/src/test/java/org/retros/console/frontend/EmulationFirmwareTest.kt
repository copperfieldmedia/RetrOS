package org.retros.console.frontend

import android.app.Application
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.retros.console.emulation.catalog.CoreFirmware
import org.retros.console.emulation.runtime.NativeFirmwareFiles.replace as writeNativeFirmware
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class EmulationFirmwareTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun firmware(hash: String? = null) = CoreFirmware("test-bios", "test_bios.bin", true, hash)

    @Test fun invalidPs2BiosDoesNotReplaceAnImportedSlot() {
        val directory=temporary.newFolder()
        val bios=CoreFirmware("ps2-bios-1","ps2-bios.bin",false,null,4194304)
        val previous=File(directory,bios.filename).apply { writeText("previous") }
        assertThrows(IllegalArgumentException::class.java) {
            writeNativeFirmware(directory,bios,ByteArrayInputStream(ByteArray(4194304)))
        }
        assertEquals("previous",previous.readText())
    }

    @Test fun validFirmwareIsWrittenOnlyAfterItsDeclaredChecksumMatches() {
        val folder = temporary.newFolder()
        val content = ByteArray(16384) { (it % 251).toByte() }
        val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(content.size.toLong(), writeNativeFirmware(folder, firmware(hash), ByteArrayInputStream(content)))
        assertArrayEquals(content, File(folder, "test_bios.bin").readBytes())
    }

    @Test fun emptyOversizeAndWrongChecksumImportsKeepExistingFirmware() {
        val folder = temporary.newFolder()
        val target = File(folder, "test_bios.bin").apply { writeText("previous firmware") }
        for ((spec, data) in listOf(firmware() to byteArrayOf(), firmware() to ByteArray(8 * 1024 * 1024 + 1), firmware().copy(sizeBytes = 64) to ByteArray(65), firmware("0".repeat(64)) to byteArrayOf(1, 2, 3))) {
            assertThrows(IllegalArgumentException::class.java) { writeNativeFirmware(folder, spec, ByteArrayInputStream(data)) }
            assertEquals("previous firmware", target.readText())
        }
    }

    @Test fun firmwareDestinationCannotEscapeItsPrivateDirectory() {
        val folder = temporary.newFolder()
        for (name in listOf("../escape.bin", "..\\escape.bin", "/absolute.bin", "..")) {
            assertThrows(IllegalArgumentException::class.java) { writeNativeFirmware(folder, firmware().copy(filename = name), ByteArrayInputStream(byteArrayOf(1))) }
        }
        assertTrue(folder.listFiles().orEmpty().isEmpty())
    }
}
