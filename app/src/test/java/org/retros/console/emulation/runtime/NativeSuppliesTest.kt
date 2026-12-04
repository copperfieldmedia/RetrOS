package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.retros.console.library.LibraryStorage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class NativeSuppliesTest {
    @get:Rule val temporary=TemporaryFolder()
    private fun isolated(): Context {
        val root=temporary.newFolder()
        return object:ContextWrapper(ApplicationProvider.getApplicationContext()) { override fun getFilesDir()=root }
    }
    @Test fun freshPublicInstallProvisionsVerifiedSnesIpl() {
        val app=isolated()
        NativeSupplies.prepare(app)
        val file=File(app.filesDir,"native-firmware/ipl.rom")
        val spec=NativeRuntime.manifest(app).cores.single {it.id=="bsnes"}.firmware.single()
        assertEquals(64,file.length())
        assertEquals(NativeSupplies.SPC_SHA,digest(file.readBytes()))
        assertTrue(spec.acceptsHash(digest(file.readBytes())))
    }
    private fun sync(app: Context, files: Map<String, ByteArray>): NativeFirmwareFiles.Result {
        val entries=files.map { (name,bytes) -> LibraryStorage.Entry(name,Uri.parse("content://test").buildUpon().appendPath(name).build(),bytes.size.toLong(),0) }
        return NativeFirmwareFiles.importFiles(app,entries,{ files.getValue(it.lastPathSegment!!).inputStream() }) {}
    }
    @Test fun singleInstallerImportsMissingFirmwareOnceAndKeepsOverrides() {
        val app=isolated()
        val folder=File(app.filesDir,"native-firmware").apply { mkdirs() }
        val files=mapOf("ds/BIOS7.BIN" to ByteArray(16384){7},"bios9.bin" to ByteArray(4096){9},
            "firmware.bin" to byteArrayOf(1),"unrelated.zip" to byteArrayOf(2),"prod.keys" to byteArrayOf(3))
        val previous=ByteArray(4096){3}
        File(folder,"bios9.bin").writeBytes(previous)
        assertEquals(NativeFirmwareFiles.Result(1,1,listOf("firmware.bin")),sync(app,files))
        assertEquals(NativeFirmwareFiles.Result(0,2,listOf("firmware.bin")),sync(app,files))
        assertArrayEquals(files.getValue("ds/BIOS7.BIN"),File(folder,"bios7.bin").readBytes())
        assertArrayEquals(previous,File(folder,"bios9.bin").readBytes())
        assertFalse(File(folder,"prod.keys").exists())
    }
    @Test fun retailPs2FilenamesShareExistingSlotsAndLeaveRoomForDistinctDumps() {
        val app=isolated()
        val bios=ByteArray(4194304).apply {"RESET ROMVER OSDSYS".toByteArray().copyInto(this)}
        val second=bios.copyOf().apply {this[128]=7}
        val files=mapOf("SCPH39001.bin" to bios,"pal/SCPH30004R.bin" to second,"old/ps2-bios.bin" to bios)
        assertEquals(NativeFirmwareFiles.Result(2,1,emptyList()),sync(app,files))
        assertEquals(NativeFirmwareFiles.Result(0,3,emptyList()),sync(app,files))
        val folder=File(app.filesDir,"native-firmware")
        assertArrayEquals(bios,File(folder,"ps2-bios.bin").readBytes())
        assertArrayEquals(second,File(folder,"ps2-bios-alt1.bin").readBytes())
        assertFalse(File(folder,"ps2-bios-alt2.bin").exists())
    }
    @Test fun folderPatchCollectionInstallsOfflineAndKeepsAnExistingCollection() {
        val app=isolated()
        val archive=ByteArrayOutputStream().also {out -> ZipOutputStream(out).use {zip ->
            zip.putNextEntry(ZipEntry("short/AB.pnach"));zip.write("comment=test".toByteArray());zip.closeEntry()
        } }.toByteArray()
        assertEquals(1,sync(app,mapOf("PATCHES.ZIP" to archive)).added)
        assertEquals(1,sync(app,mapOf("patches.zip" to byteArrayOf(0))).kept)
        assertEquals(1,Ps2PatchArchive.count(NativeSupplies.patchFile(app)))
    }
}
