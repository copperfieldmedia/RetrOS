package org.retros.console.emulation.runtime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WiiUSystemFilesTest {
    @Test fun importedMiiFilesFollowReplacementsAndPreserveInstalledSystemData() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val specs=NativeRuntime.manifest(context).cores.single {it.id=="cemu"}.firmware
        val spec=specs.single {it.filename=="FFLResMiddle.dat"}
        val root=Files.createTempDirectory(context.cacheDir.toPath(),"wiiu-firmware-test-").toFile()
        try {
            val firmware=File(root,"firmware")
            val saves=File(root,"saves")
            val content=File(saves,"Cemu/mlc01/sys/title/0005001b/10056000/content")
            val bytes=ByteArray(checkNotNull(spec.sizeBytes)) { 17 }
            NativeFirmwareFiles.replace(firmware,spec,bytes.inputStream())
            val userFile=File(content,"FFLResHigh.dat")
            check(content.mkdirs())
            userFile.writeText("previously installed")
            File(firmware,userFile.name).writeText("second copy")
            WiiUContent.prepareSaves(firmware,saves,specs)
            val imported=File(content,spec.filename)
            assertTrue(Files.isSymbolicLink(imported.toPath()))
            assertArrayEquals(bytes,imported.readBytes())
            bytes[0]=42
            NativeFirmwareFiles.replace(firmware,spec,bytes.inputStream())
            WiiUContent.prepareSaves(firmware,saves,specs)
            assertArrayEquals(bytes,imported.readBytes())
            assertEquals("previously installed",userFile.readText())
            assertFalse(File(content,"keys.txt").exists())
        }finally {root.deleteRecursively()}
    }
}
