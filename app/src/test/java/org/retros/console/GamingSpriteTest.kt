package org.retros.console

import androidx.compose.ui.graphics.asAndroidBitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.theme.GamingSymbols
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GamingSpriteTest {
    @Test fun cachedTexturesRetainAllOutlinesAndTransparentPadding() {
        val images=GamingSymbols.sprites(.625f)
        assertEquals(GamingSymbols.all.map {it.id}.toSet(),images.keys)
        assertSame(images,GamingSymbols.sprites(.626f))
        for((id,image) in images) {
            val bitmap=image.asAndroidBitmap()
            val pixels=IntArray(512*512);bitmap.getPixels(pixels,0,512,0,0,512,512)
            assertTrue("$id has a visible outline",pixels.count {it ushr 24>0}>100)
            assertEquals("$id keeps transparent padding",0,pixels.first())
            assertTrue("$id is tintable white",pixels.filter {it ushr 24>0}.all {it and 0xFFFFFF==0xFFFFFF})
        }
    }
}
