package org.retros.console

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.theme.*
import org.retros.console.transfer.companionPalette
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=android.app.Application::class)
class GamingBackgroundTest {
    @Test fun oldThemesRemainCompatibleAndNewControlsRoundTrip() {
        val original=JSONObject(ThemeSpec().json());original.keys().asSequence().filter {it.startsWith("symbol")}.toList().forEach(original::remove)
        assertEquals(ThemeSpec(),ThemeSpec.parse(original.toString()))
        val custom=ThemeSpec(background="gaming",symbolSet="games",symbolColors="custom",symbolColor="#FF5500",symbolSecondary="#00FF00",symbolMotion="float",symbolCount=28,symbolGlow=1f,symbolOpacity=1f,symbolRotation=0f)
        assertEquals(custom,ThemeSpec.parse(custom.json()))
        val invalid=listOf("symbolCount" to 999,"symbolSize" to -1,"symbolColors" to "url","symbolColor" to "https://bad","symbolMotion" to "unknown")
        invalid.forEach {(key,value)->assertTrue(runCatching {ThemeSpec.parse(JSONObject(custom.json()).put(key,value).toString())}.isFailure)}
    }
    @Test fun bundledSvgPathsAndReflectedMotionStayUsableAtViewportEdges() {
        assertEquals(12,GamingSymbols.all.size)
        assertEquals(setOf("consoles","games"),GamingSymbols.all.map {it.category}.toSet())
        assertTrue(GamingSymbols.all.all {it.paths.isNotEmpty() && it.paths.none {p->p.isEmpty}})
        for(motion in ThemeSpec.symbolMotions)for(size in listOf(0f,1f))for((w,h) in listOf(1280f to 800f,360f to 760f,800f to 150f)) {
            val spec=ThemeSpec(symbolMotion=motion,symbolSize=size,symbolCount=28)
            for(i in 0..27)for(time in listOf(0f,.1f,100f,10000f)) {
                val p=SymbolMotion.pose(i,w,h,time,spec);val radius=p.size*.78f
                assertTrue(p.x-radius>=0f && p.x+radius<=w && p.y-radius>=0f && p.y+radius<=h)
            }
        }
        assertEquals(1f,SymbolMotion.reflect(1f),.0001f)
        assertEquals(SymbolMotion.reflect(.9999f),SymbolMotion.reflect(1.0001f),.0001f)
    }
    @Test fun maximumWhiteSymbolsKeepTextReadableAndExportExactSettings() {
        for(accent in listOf("#FFFFFF","#000000","#00FF00","#FF00FF","#4DE4FF")) {
            val spec=ThemeSpec(background="gaming",accent=accent,secondary="#FFFFFF",intensity=1f,opacity=.5f,symbolColors="custom",symbolColor="#FFFFFF",symbolSecondary="#FFFFFF",symbolCount=28,symbolGlow=1f,symbolOpacity=1f)
            val t=themeTokens(spec)
            val glow=t.accent.copy(alpha=.075f).compositeOver(t.secondary.copy(alpha=.066f).compositeOver(t.background))
            val brightest=Color.White.copy(alpha=.30f).compositeOver(glow)
            for(surface in listOf(brightest,t.panel.compositeOver(brightest),t.elevated))for(ink in listOf(t.text,t.muted,t.accentText,t.secondaryText))
                assertTrue("Unreadable at $accent",contrastRatio(ink,surface)>=4.5f)
            val synced=companionPalette(spec).getJSONObject("ambient")
            assertEquals("gaming",synced.getString("style"));assertEquals(28,synced.getInt("symbolCount"));assertEquals("#FFFFFF",synced.getString("symbolColor"))
        }
    }
}
