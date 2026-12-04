package org.retros.console.emulation.runtime

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.library.SystemFolders
import org.retros.console.library.WiiUTitle
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class GearsystemCemuIntegrationTest {
    private val cores get()=NativeRuntime.manifest(ApplicationProvider.getApplicationContext()).cores

    @Test fun menusMatchBothCompiledCoresAndSaveActionsReflectTheirCapabilities() {
        for(id in listOf("gearsystem","cemu")) {
            val core=cores.single {it.id==id}
            val contractFile="native/cores/$id/catalog-options.json"
            val contract=JSONObject(listOf(File(contractFile),File("../$contractFile")).first(File::isFile).readText())
            val reported=listOfNotNull(contract.getJSONArray("options"),contract.optJSONArray("titleOptions")).flatMap {group->
                (0 until group.length()).map(group::getJSONObject)
            }
            assertEquals(reported.size,core.coreOptions.options.size)
            for(option in reported) {
                val exposed=core.coreOptions.byKey.getValue(option.getString("key"))
                val values=option.getJSONArray("values")
                assertEquals((0 until values.length()).map(values::getString).toSet(),exposed.choices)
                assertTrue(exposed.accepts(exposed.defaultValue))
            }
            assertEquals(contract.getString("extensions").split('|').toSet(),core.contentExtensions)
            assertEquals(id=="gearsystem","serialize" in core.capabilities)
        }
        assertEquals(setOf("mastersystem","gamegear","sg-1000"),cores.single {it.id=="gearsystem"}.systems)
        val wiiu=cores.single {it.id=="cemu"}
        assertEquals(setOf("vulkan"),wiiu.renderBackends)
        assertEquals(setOf("arm64-v8a"),wiiu.abis)
        assertFalse(wiiu.coreOptions.byKey.getValue("cemu_vk_accurate_barriers").restartRequired)
        assertTrue(wiiu.coreOptions.byKey.getValue("cemu_cpu_mode").restartRequired)
        assertEquals(listOf("keys.txt"),NativeFirmwarePolicy.required(wiiu,emptyMap(),"wux").map {it.filename})
        assertTrue(NativeFirmwarePolicy.required(wiiu,emptyMap(),"wua").isEmpty())
        assertEquals("sg-1000",SystemFolders.system("SEGA SG-1000"))
        assertEquals("wiiu",SystemFolders.system("Nintendo Wii U"))
    }

    @Test fun extractedGamesKeepTheirOwnResourcesAndGetOneLibraryEntry() {
        val boot="WiiU/First/code/game.rpx"
        val content="WiiU/First/content/sound/bank.bin"
        val ignored="WiiU/Other/content/sound/bank.bin"
        assertTrue(WiiUTitle.launcher(boot))
        assertFalse(WiiUTitle.launcher("WiiU/First/content/editor.elf"))
        assertEquals("First",WiiUTitle.displayTitle(boot,"game"))
        assertEquals(listOf(boot,content),WiiUTitle.companions(boot,listOf(boot,content,ignored)))
        assertTrue(WiiUTitle.transferFile(content.split('/')))
        assertFalse(WiiUTitle.transferFile("WiiU/First/content/keys.txt".split('/')))
        assertFalse(WiiUTitle.transferFile("N64/First/content/sound/bank.bin".split('/')))
        val ticket="WiiU/First/title.tmd"
        val data="WiiU/First/00000001.app"
        assertEquals(listOf(ticket,data),WiiUTitle.companions(ticket,listOf(ticket,data,"WiiU/Other/00000001.app",content)))
        assertEquals("First",WiiUTitle.displayTitle(ticket,"title"))
        assertFalse(WiiUTitle.launcher("WiiU/First/unrelated.tmd"))
    }
}
