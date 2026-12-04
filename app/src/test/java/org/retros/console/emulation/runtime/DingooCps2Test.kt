package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DingooCps2Test {
    @get:Rule val tmp = TemporaryFolder()
    private val code = "test program".toByteArray()
    private val art = "test graphics".toByteArray()
    private fun chip(name: String, bytes: ByteArray) =
        DingooCps2.Chip(name, bytes.size.toLong(), CRC32().apply { update(bytes) }.value)
    private val board = DingooCps2.Driver("revision", listOf(chip("program.bin", code), chip("gfx.bin", art)))

    private fun zip(name: String, bytes: ByteArray) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
    }.toByteArray()
    private fun container(vararg sets: Pair<String,ByteArray>) = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).use { d ->
            d.write(byteArrayOf(67,80,50,0))
            for ((name, bytes) in sets.toList() + ("cache" to byteArrayOf(1))) {
                d.write(name.toByteArray().copyOf(256))
                d.writeInt(Integer.reverseBytes(bytes.size))
                d.write(bytes)
            }
        }
    }.toByteArray()
    @Test fun resolvesOldBoardNameAndEmbeddedParentWithoutExtractingArchivePaths() {
        val file = container("old" to zip("../program.bin", code), "parent" to zip("parent.01", art))
        val result = DingooCps2.prepare(file.inputStream(), tmp.newFolder(), listOf(board), { false })
        ZipFile(result.path).use { z ->
            assertEquals(setOf("program.bin", "gfx.bin"), z.entries().asSequence().map { it.name }.toSet())
            assertArrayEquals(art, z.getInputStream(z.getEntry("gfx.bin")).readBytes())
        }
        assertEquals("revision.zip", java.io.File(result.path).name)
        assertEquals(1, result.discDirectory!!.list()!!.size)
    }
    @Test fun rejectsIncompleteAmbiguousAndTruncatedPackages() {
        val missing = container("revision" to zip("code", code))
        assertThrows(IllegalArgumentException::class.java) { DingooCps2.prepare(missing.inputStream(), tmp.newFolder(), listOf(board), { false }) }
        val complete = container("older" to zip("code", code), "parent" to zip("graphics", art))
        assertThrows(IllegalArgumentException::class.java) {
            DingooCps2.prepare(complete.inputStream(), tmp.newFolder(), listOf(board, board.copy(name = "other")), { false })
        }
        assertThrows(java.io.EOFException::class.java) { DingooCps2.prepare(complete.copyOf(280).inputStream(), tmp.newFolder(), listOf(board), { false }) }
    }
    @Test fun anIncompleteCloneCannotSilentlyLaunchItsEmbeddedParent() {
        val parent = DingooCps2.Driver("parent", listOf(chip("gfx.bin", art)))
        val incomplete = container("revision" to zip("damaged", art), "parent" to zip("graphics", art))
        assertThrows(IllegalArgumentException::class.java) {
            DingooCps2.prepare(incomplete.inputStream(), tmp.newFolder(), listOf(board, parent)) { false }
        }
    }
}
