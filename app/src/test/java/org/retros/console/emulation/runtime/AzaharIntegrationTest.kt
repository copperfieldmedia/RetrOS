package org.retros.console.emulation.runtime

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.retros.console.library.SystemFolders
import org.retros.console.model.Systems
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class AzaharIntegrationTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun libraryAndMenusMatchThePackagedCoreContract() {
        val core=NativeRuntime.manifest(ApplicationProvider.getApplicationContext()).cores.single { it.id=="azahar" }
        val raw=listOf(File("../native/cores/azahar/catalog-options.json"),File("native/cores/azahar/catalog-options.json")).first(File::isFile)
        val contract=JSONObject(raw.readText())
        val reported=contract.getJSONArray("options")
        assertEquals(reported.length(),core.coreOptions.options.size)
        for(i in 0 until reported.length()) {
            val o=reported.getJSONObject(i);val option=core.coreOptions.byKey.getValue(o.getString("key"))
            val values=o.getJSONArray("values")
            assertEquals((0 until values.length()).map(values::getString).toSet(), option.choices)
            assertEquals(o.getString("category"),option.category)
            assertTrue(option.accepts(option.defaultValue))
        }
        assertEquals(contract.getString("extensions").split('|').toSet(),core.contentExtensions)
        assertTrue("serialize" in core.capabilities)
        assertEquals("OpenGL",core.coreOptions.byKey.getValue("citra_graphics_api").defaultValue)
        assertTrue(core.coreOptions.byKey.getValue("citra_graphics_api").restartRequired)
        assertFalse(core.coreOptions.byKey.getValue("citra_layout_option").restartRequired)
        assertTrue(core.coreOptions.byKey.getValue("citra_layout_option").choices.containsAll(listOf("single_screen","picture_in_picture","side_by_side")))
        assertEquals(setOf("20","30","40"),core.coreOptions.byKey.getValue("citra_pip_width").choices)
        assertEquals(setOf("top_left","top_right","bottom_left","bottom_right"),core.coreOptions.byKey.getValue("citra_pip_corner").choices)
        for(key in listOf("citra_pip_width","citra_pip_corner","citra_enable_touch_pointer_timeout","citra_analog_function"))
            assertFalse(core.coreOptions.byKey.getValue(key).restartRequired)
        for(alias in listOf("n3ds","Nintendo 3DS","3ds"))assertEquals("n3ds",SystemFolders.system(alias))
        assertEquals("n3ds",Systems.detect("Zelda.3ds"))
        assertTrue(NativeRuntime.requestExtension(core,"zip") in core.contentExtensions)
        assertEquals(setOf(10,11,12,13),NativeTouchLayout.shoulders("n3ds").map{it.second}.toSet())
        assertTrue(NativeTouchLayout.analog("n3ds"))
    }

    @Test fun aRejectedImportPreservesTheCurrentPackAndItsEnabledState() {
        val mods=AzaharMods(temp.root,"one")
        val original=mods.install("original.ips","PATCHEOF".byteInputStream())
        mods.enable(false)
        fun pack(name: String,data: ByteArray): ByteArray {
            val bytes=ByteArrayOutputStream()
            ZipOutputStream(bytes).use { it.putNextEntry(ZipEntry(name));it.write(data);it.closeEntry() }
            return bytes.toByteArray()
        }
        for((name,bytes) in listOf("bad.ips" to "PATCH".toByteArray(),
            "bad.zip" to pack("romfs/../replacement",byteArrayOf(1)),
            "unrelated.zip" to pack("readme.txt",byteArrayOf(1)))) {
            assertTrue(runCatching {mods.install(name,bytes.inputStream())}.isFailure)
            assertEquals(original.copy(enabled=false),mods.selected())
        }
        val next=mods.install("translated.zip",pack("load/mods/0004000000033500/romfs/text.bin",byteArrayOf(1)).inputStream())
        assertTrue(next.enabled);assertEquals("0004000000033500",next.title)
        assertNull(AzaharMods(temp.root,"another game").selected())
    }
}
