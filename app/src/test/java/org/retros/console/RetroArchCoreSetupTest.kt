package org.retros.console

import android.net.Uri
import android.provider.DocumentsContract
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.emulator.RetroArchCores
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=android.app.Application::class)
class RetroArchCoreSetupTest {
    private val name="snes9x_libretro_android.so"
    private fun elf()=ByteArray(128).apply {this[0]=0x7f;this[1]=69;this[2]=76;this[3]=70;this[4]=2;this[5]=1;this[6]=1;this[16]=3;this[18]=183.toByte()}
    private fun zip(vararg entries: Pair<String,ByteArray>)=ByteArrayOutputStream().also {out -> ZipOutputStream(out).use {z -> entries.forEach {(name,data)->z.putNextEntry(ZipEntry(name));z.write(data);z.closeEntry()} }}.toByteArray()
    private fun target()=File.createTempFile("retros-core-test",".so").apply {delete()}
    @Test fun invalidAndForeignCorePathsAreRejectedBeforeFolderSetup() {
        val game=org.retros.console.model.Game("g","Game","snes")
        val data="/data/user/0/com.retroarch"
        assertEquals("$data/cores/$name",RetroArchCores.corePath(game,emptyMap(),data))
        assertEquals("$data/cores/$name",RetroArchCores.corePath(game,mapOf("core_snes" to "$data/cores/$name"),data))
        for(value in listOf("../snes9x","", "/data/user/10/com.retroarch/cores/$name","/data/user/0/other/cores/$name")) {
            if(value.isNotEmpty())assertThrows(IllegalArgumentException::class.java) {RetroArchCores.corePath(game,mapOf("core_snes" to value),data)}
        }
    }
    @Test fun onlyExactCurrentUserCoreTreeIsAccepted() {
        val pkg="com.retroarch";val data="/data/user/10/$pkg"
        fun uri(path: String,authority: String="$pkg.documents")=DocumentsContract.buildTreeDocumentUri(authority,path)
        assertTrue(RetroArchCores.validFolder(uri("$data/cores"),pkg,data))
        for(path in listOf(data,"$data/cores2","$data/cores/../files","/data/user/0/$pkg/cores","/data/data/$pkg/cores"))assertFalse(RetroArchCores.validFolder(uri(path),pkg,data))
        assertFalse(RetroArchCores.validFolder(uri("$data/cores","other.documents"),pkg,data))
        assertFalse(RetroArchCores.validFolder(Uri.parse("file://$data/cores"),pkg,data))
    }
    @Test fun installedRuntimeAbiTakesPriorityOverPackageVariant() {
        assertEquals("armeabi-v7a",RetroArchCores.emulatorAbi("/data/app/example/lib/arm","retroarch"))
        assertEquals("arm64-v8a",RetroArchCores.emulatorAbi("/data/app/example/lib/arm64","retroarch"))
        assertEquals("x86_64",RetroArchCores.emulatorAbi("/data/app/example/lib/x86_64","retroarch"))
        assertThrows(IllegalArgumentException::class.java) {RetroArchCores.emulatorAbi("/unknown","retroarch")}
    }
    @Test fun exactCoreIsExtractedAndHasExpectedBytes() {
        val file=target()
        try {RetroArchCores.extract(zip(name to elf()).inputStream(),name,"arm64-v8a",file);assertArrayEquals(elf(),file.readBytes())} finally {file.delete()}
    }
    @Test fun unexpectedArchivesAndWrongArchitectureNeverLeaveOutput() {
        val wrong=elf().apply {this[18]=40}
        val executable=elf().apply {this[16]=2}
        val bigEndian=elf().apply {this[5]=2}
        for(bytes in listOf(zip("../$name" to elf()),zip("/$name" to elf()),zip("folder/$name" to elf()),zip(name to elf(),"extra.txt" to byteArrayOf(1)),zip(name to wrong),zip(name to executable),zip(name to bigEndian),zip(name to byteArrayOf(1,2,3)))) {
            val file=target()
            assertThrows(Exception::class.java) {RetroArchCores.extract(bytes.inputStream(),name,"arm64-v8a",file)}
            assertFalse(file.exists())
        }
    }
    @Test fun cancellationCleansTheUncommittedDownload() {
        val file=target()
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {RetroArchCores.extract(zip(name to elf()).inputStream(),name,"arm64-v8a",file) {throw kotlinx.coroutines.CancellationException("fixture")}}
        assertFalse(file.exists())
    }
}
