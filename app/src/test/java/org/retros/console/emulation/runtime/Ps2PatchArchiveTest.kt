package org.retros.console.emulation.runtime

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Ps2PatchArchiveTest {
    @get:Rule val temporary=TemporaryFolder()
    private fun zip(vararg entries: Pair<String,String>): ByteArray {
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use { archive ->
            for((name,content) in entries) {
                archive.putNextEntry(ZipEntry(name));archive.write(content.toByteArray());archive.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test fun normalisesCollectionFoldersCaseAndShortGameCrcs() {
        val destination=File(temporary.root,"patches.zip")
        val source=zip("pack/README.md" to "notes","pack/patches/slus-20062_5e115fb6.PNACH" to "[Widescreen 16:9]","SLES-50396_B6F7BA5.pnach" to "patch=1")
        assertEquals(2,Ps2PatchArchive.install(destination,source.inputStream()))
        ZipFile(destination).use {
            assertNotNull(it.getEntry("SLUS-20062_5E115FB6.pnach"))
            assertNotNull(it.getEntry("SLES-50396_0B6F7BA5.pnach"))
        }
    }

    @Test fun damagedDuplicateAndEscapingArchivesPreserveTheInstalledCollection() {
        val destination=File(temporary.root,"patches.zip")
        Ps2PatchArchive.install(destination,zip("12345678.pnach" to "[Original]").inputStream())
        val previous=destination.readBytes()
        for(bytes in listOf(byteArrayOf(1,2,3),zip("README" to "empty"),zip("../12345678.pnach" to "x"),
                zip("12345678.pnach" to "x","nested/12345678.PNACH" to "y"),zip("12345678.pnach" to "\u0000"))) {
            assertTrue(runCatching { Ps2PatchArchive.install(destination,bytes.inputStream()) }.isFailure)
            assertArrayEquals(previous,destination.readBytes())
        }
        assertEquals(1,Ps2PatchArchive.count(destination))
    }
}
