package org.retros.console.emulation.shaders

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.retros.console.emulation.catalog.CoreSettingsLayer
import org.retros.console.emulation.settings.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class ShaderPresetTest {
    @Test fun glesStagesKeepParameterUniformsAndStripFrontendMetadata() {
        val source = "#version 300 es\n#pragma parameter LEVEL \"Grid strength\" 0.5 0.0 1.0\nuniform float LEVEL;"
        for (kind in listOf("VERTEX", "FRAGMENT")) {
            val compiled = ShaderChain.stage(source, kind)
            assertTrue(compiled.startsWith("#version 300 es\n#define $kind 1"))
            assertTrue(compiled.contains("uniform float LEVEL;"))
            assertFalse(compiled.contains("Grid strength"))
        }
    }
    private val files=mapOf(
        "custom.glslp" to "#reference \"base/start.glslp\"\nLEVEL = 0.75",
        "base/start.glslp" to "shaders=2\nshader0=pass.glsl\nalias0=Colour\nscale_type0=source\nscale0=2\nshader1=../final.glsl\n",
        "base/pass.glsl" to "#include \"../values.inc\"",
        "values.inc" to "#pragma parameter LEVEL \"Strength\" 0.5 0.0 1.0 0.05",
        "final.glsl" to "uniform sampler2D ColourTexture;"
    )
    private fun read(tree: Map<String,String> = files) = ShaderPresetReader.read("custom.glslp"){tree.getValue(it).toByteArray()}
    @Test fun referencedPassesKeepTheirOriginalDirectoriesAndUseViewportForLastPass() {
        val preset=read()
        assertEquals(listOf("base/pass.glsl","final.glsl"),preset.passes.map {it.file})
        assertEquals(320,preset.passes[0].x.pixels(160,1920))
        assertEquals(1920,preset.passes[1].x.pixels(320,1920))
        assertEquals("Colour",preset.passes[0].alias)
        assertEquals(.75f,preset.parameters.single().initial)
        assertEquals(.85f,preset.parameters.single().clamp(.84f),.0001f)
    }
    @Test fun invalidReferencesAndUnsupportedFormatsAreReportedBeforeActivation() {
        for(line in listOf("#reference \"custom.glslp\"","#reference \"../outside.glslp\"","shaders=1\nshader0=file.slang","shaders=13",
                "#reference \"base/start.glslp\"\nfeedback_pass=2","#reference \"base/start.glslp\"\nscale0=Infinity")) {
            assertTrue(line,runCatching {read(files+("custom.glslp" to line))}.isFailure)
        }
        val preset=read(files+("custom.glslp" to "#reference \"base/start.glslp\"\nfeedback_pass=0"))
        val gl=ShaderBindings(preset,1)
        assertEquals(ImageRef(ImageKind.HISTORY,0),gl.texture("PrevTexture"))
        assertEquals(ImageRef(ImageKind.HISTORY,1),gl.size("Prev1InputSize"))
        assertEquals(ImageRef(ImageKind.FEEDBACK,0),gl.texture("FeedbackTexture"))
    }
    @Test fun slangStagesReferencesHistoryAndFeedbackResolveBySemantic() {
        val pack=mapOf("effects/game.slangp" to "#reference \"base.slangp\"\nFOCUS=0.8",
            "effects/base.slangp" to "shaders=2\nshader0=filter.slang\nalias0=First\nshader1=second.slang",
            "effects/filter.slang" to "#version 450\n#pragma include_optional \"absent.h\"\n#include \"common.h\"\n#pragma stage vertex\nvertexOnly\n#pragma stage fragment\nfragmentOnly",
            "effects/second.slang" to "#pragma stage vertex\nv\n#pragma stage fragment\nf",
            "effects/common.h" to "#pragma parameter FOCUS \"Focus\" 0.5 0 1 .1\n#pragma name Glow\n#pragma format R16G16B16A16_SFLOAT")
        val preset=ShaderPresetReader.read("effects/game.slangp"){(pack[it] ?: throw java.io.FileNotFoundException(it)).toByteArray()}
        val first=preset.passes.first().slang!!
        assertTrue(preset.isSlang && "vertexOnly" in first.vertex && "fragmentOnly" !in first.vertex)
        assertTrue("fragmentOnly" in first.fragment && "vertexOnly" !in first.fragment)
        assertEquals(.8f,preset.parameters.single().initial)
        assertEquals("R16G16B16A16_SFLOAT",first.format)
        val bindings=ShaderBindings(preset,1)
        assertEquals(ImageRef(ImageKind.ORIGINAL),bindings.texture("OriginalHistory0"))
        assertEquals(ImageRef(ImageKind.HISTORY,6),bindings.size("OriginalHistorySize7"))
        assertEquals(ImageRef(ImageKind.FEEDBACK,0),bindings.size("GlowFeedbackSize"))
        assertEquals(bindings.texture("FirstFeedback"),bindings.texture("PassFeedback0"))
        assertEquals(ImageRef(ImageKind.PASS,0),bindings.texture("First"))
        for(name in listOf("PassOutput1","PassFeedback2","OriginalHistory17","NotATexture"))
            assertTrue(name,runCatching {bindings.texture(name)}.isFailure)
    }
    @Test fun coreGameAndSessionKeepParametersWithTheirPresetAndResetOnlyThatField() {
        val original=HostSettings()
        val core=original.copy(shader=ShaderSelection("crt-soft",mapOf("STRENGTH" to .6f)))
        val patch=HostSettingsLayers.diff(original,core)
        assertEquals(setOf("videoShader"),patch.values.keys)
        val game=HostSettingsLayers.diff(core,core.copy(shader=ShaderSelection("lcd-grid"),autosave=false))
        val layers=mapOf(CoreSettingsLayer.CORE to patch,CoreSettingsLayer.GAME to game)
        val selected=HostSettingsLayers.resolve(layers).settings
        assertEquals("lcd-grid",selected.shader.id)
        assertTrue(selected.shader.parameters.isEmpty())
        val reset=HostSettingsLayers.resetField(game,"videoShader")
        val inherited=HostSettingsLayers.resolve(layers+(CoreSettingsLayer.GAME to reset)).settings
        assertFalse(inherited.autosave)
        assertEquals(core.shader,inherited.shader)
        assertEquals(inherited,HostSettings.parse(inherited.encode()))
        val off=HostSettingsLayers.diff(selected,selected.copy(shader=ShaderSelection()))
        assertEquals("off",HostSettingsLayers.resolve(layers+(CoreSettingsLayer.SESSION to off)).settings.shader.id)
        assertEquals("off",HostSettingsLayers.resolve(emptyMap()).settings.shader.id)
    }
}
