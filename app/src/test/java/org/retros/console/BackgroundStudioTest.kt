package org.retros.console

import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.theme.*
import org.retros.console.input.ControllerPageScroll
import org.retros.console.emulation.settings.HostSettings
import androidx.compose.ui.graphics.asAndroidBitmap

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],manifest=Config.NONE,application=android.app.Application::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class BackgroundStudioTest {
    @Test fun transformedN64OutlineRendersWithinItsFullViewBox() {
        val icon=StudioIcons.all.single {it.asset=="c1af93658c3f929d757a316c.svg"}
        val bitmap=StudioIcons.sprites(listOf(icon),0f,"battery").getValue(icon.id).asAndroidBitmap()
        for(left in listOf(0,64))for(top in listOf(0,64)) {
            var visible=0
            for(x in left until left+64)for(y in top until top+64)if(bitmap.getPixel(x,y) ushr 24>0)visible++
            assertTrue("N64 outline missing from quadrant $left,$top",visible>100)
        }
    }
    @Test fun allProvidedPacksAndPresetsAreUsableAndThemesRoundTrip() {
        assertEquals(632,StudioIcons.all.size);assertEquals(62,StudioIcons.packs.size);assertEquals(632,StudioIcons.all.map {it.id}.toSet().size)
        for(preset in StudioIcons.presets){assertEquals(preset.spec,StudioSpec.parse(preset.spec.json()));assertTrue(StudioIcons.instances(preset.spec,StudioContext()).isNotEmpty())}
        val theme=ThemeSpec(background="studio",studio=StudioIcons.presets[2].spec);assertEquals(theme,ThemeSpec.parse(theme.json()))
    }
    @Test fun lowEndLimitsAndSelectionStayBounded() {
        val spec=StudioSpec(density=64,quality="high",selectedPacks=StudioIcons.packs)
        assertEquals(48,StudioIcons.instances(spec,StudioContext()).size);assertEquals(12,StudioIcons.instances(spec,StudioContext(),true).size)
        assertEquals(15,spec.fps(true));assertTrue(StudioIcons.instances(spec.copy(selectedPacks=emptyList()),StudioContext()).isEmpty())
        assertTrue(StudioIcons.resolve(spec.copy(selectionMode="game"),StudioContext("gamecube","Hot Wheels: World Race")).contains("Hot Wheels"))
    }
    @Test fun rasterCacheNeverKeepsTheWholeCatalogue() {
        for(batch in StudioIcons.all.take(90).chunked(15)) {val sprites=StudioIcons.sprites(batch,8f,"battery");assertEquals(batch.size,sprites.size);assertTrue(sprites.values.all {it.width==128 && it.height==128})}
        assertTrue(StudioIcons.cachedCount()<=64)
    }
    @Test fun rightStickHasDeadzoneAndSymmetricProgressiveSpeed() {
        assertEquals(0f,ControllerPageScroll.velocity(.2f));assertEquals(0f,ControllerPageScroll.velocity(Float.NaN))
        assertTrue(ControllerPageScroll.velocity(.5f)>0);assertTrue(ControllerPageScroll.velocity(.5f)<ControllerPageScroll.velocity(1f))
        assertEquals(-ControllerPageScroll.velocity(1f),ControllerPageScroll.velocity(-1f));assertEquals(1500f,ControllerPageScroll.velocity(2f))
    }
    @Test fun metricsSettingsValidateAndPersistWithoutChangingOtherOptions() {
        val host=HostSettings().copy(metricsEnabled=true,metricsMask=255,metricsPosition="bottom-right")
        assertEquals(host,HostSettings.parse(host.encode()));assertTrue(runCatching {host.copy(metricsMask=256)}.isFailure)
    }
}
