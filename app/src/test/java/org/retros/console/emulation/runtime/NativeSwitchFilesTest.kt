package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NativeSwitchFilesTest {
    @get:Rule val temporary=TemporaryFolder()
    private val one="1".repeat(32)+".nca"
    private val two="2".repeat(32)+".nca"
    private fun archive(vararg names: String,size: Int=0xc00): ByteArray=ByteArrayOutputStream().also {bytes->ZipOutputStream(bytes).use {zip->names.forEach {name->zip.putNextEntry(ZipEntry(name));zip.write(ByteArray(size){42});zip.closeEntry()}}}.toByteArray()
    private fun target(root: File)=File(root,"nand/system/Contents/registered")
    @Test fun importsWrapperFolderAndAtomicallyReplacesOldFirmware() {
        val root=temporary.newFolder();assertEquals(1,NativeSwitchFiles.install(root,archive(one).inputStream()))
        assertEquals(1,NativeSwitchFiles.install(root,archive("Firmware/$two").inputStream()))
        assertEquals(listOf(two),target(root).list()!!.toList());assertEquals(0xc00L,File(target(root),two).length())
    }
    @Test fun traversalKeepsExistingFirmwareAndWritesNothingOutsideTarget() {
        val root=temporary.newFolder();NativeSwitchFiles.install(root,archive(one).inputStream())
        assertThrows(IllegalArgumentException::class.java){NativeSwitchFiles.install(root,archive("../$two").inputStream())}
        assertEquals(listOf(one),target(root).list()!!.toList());assertFalse(File(root,two).exists())
    }
    @Test fun truncatedNcaAndMixedArchiveDoNotReplaceExistingFiles() {
        val root=temporary.newFolder();NativeSwitchFiles.install(root,archive(one).inputStream())
        for(bytes in listOf(archive(two,size=30),archive(two,"notes.txt"))) {
            assertThrows(IllegalArgumentException::class.java){NativeSwitchFiles.install(root,bytes.inputStream())}
            assertTrue(File(target(root),one).isFile);assertFalse(File(target(root),two).exists())
        }
    }
    @Test fun duplicateFlattenedNamesAreRejected() {
        val root=temporary.newFolder()
        assertThrows(IllegalArgumentException::class.java){NativeSwitchFiles.install(root,archive(one,"wrapper/$one").inputStream())}
        assertFalse(target(root).exists())
    }
    @Test fun cancellationPreservesPreviousFirmware() {
        val root=temporary.newFolder();NativeSwitchFiles.install(root,archive(one).inputStream());var calls=0
        assertThrows(IllegalStateException::class.java){NativeSwitchFiles.install(root,archive(two).inputStream()){if(++calls==2)error("cancelled")}}
        assertTrue(File(target(root),one).isFile);assertFalse(File(target(root).parentFile,".retros-incoming").exists())
    }
    @Test fun recoversAnInterruptedDirectorySwapBeforeStartingCore() {
        val root=temporary.newFolder();val parent=target(root).parentFile;val previous=File(parent,".retros-previous").apply {mkdirs()}
        File(previous,one).writeBytes(ByteArray(0xc00));File(parent,".retros-incoming").mkdir()
        NativeSwitchFiles.recover(root)
        assertTrue(File(target(root),one).isFile);assertFalse(previous.exists());assertFalse(File(parent,".retros-incoming").exists())
    }
}
