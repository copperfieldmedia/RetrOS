package org.retros.console.theme

import org.json.JSONObject

data class ThemeSpec(
    val version: Int = 1, val name: String = "Arctic", val accent: String = "#4DE4FF", val secondary: String = "#B69AFF",
    val background: String = "aurora", val intensity: Float = .45f, val speed: Float = .35f,
    val opacity: Float = .94f, val radius: Int = 18, val reducedMotion: Boolean = false,
    val highContrast: Boolean = false, val lowPower: Boolean = false, val textScale: Float = 1f,
    val safeArea: Int = 16,
    val symbolSet: String = "mixed", val symbolMotion: String = "bounce",
    val symbolColors: String = "theme", val symbolColor: String = "#4DE4FF", val symbolSecondary: String = "#B69AFF",
    val symbolCount: Int = 14, val symbolSize: Float = .5f, val symbolGlow: Float = .65f,
    val symbolOpacity: Float = .85f, val symbolRotation: Float = .35f,
    val studio: StudioSpec=StudioSpec(),
    val motionIntensity: Float = .75f, val artworkScenes: Boolean = true, val navigationSounds: Boolean = false
) {
    fun json() = JSONObject().put("version",version).put("name",name).put("accent",accent).put("secondary",secondary).put("background",background).put("intensity",intensity).put("speed",speed).put("opacity",opacity).put("radius",radius).put("reducedMotion",reducedMotion).put("highContrast",highContrast).put("lowPower",lowPower).put("textScale",textScale).put("safeArea",safeArea)
        .put("symbolSet",symbolSet).put("symbolMotion",symbolMotion).put("symbolColors",symbolColors).put("symbolColor",symbolColor).put("symbolSecondary",symbolSecondary)
        .put("symbolCount",symbolCount).put("symbolSize",symbolSize).put("symbolGlow",symbolGlow).put("symbolOpacity",symbolOpacity).put("symbolRotation",symbolRotation).put("studio",studio.json()).put("motionIntensity",motionIntensity).put("artworkScenes",artworkScenes).put("navigationSounds",navigationSounds).toString(2)
    companion object {
        val backgrounds = listOf("studio", "gaming", "aurora", "nebula", "prism", "stars", "static")
        val symbolSets=listOf("mixed","consoles","games")
        val symbolMotions=listOf("float","bounce")
        val symbolColorModes=listOf("theme","custom","cycle")
        val presets get() = listOf(ThemeSpec(), ThemeSpec(name="Ember", accent="#FFBF86", secondary="#FF8FAB", background="prism"), ThemeSpec(name="Quiet night", accent="#FFFFFF", secondary="#B8CDE0", background="static", reducedMotion=true, highContrast=true))
        fun parse(text: String): ThemeSpec {
            require(text.length <= 32768) { "Theme is too large (32 KB maximum)." }
            val j = JSONObject(text)
            require(j.getInt("version") == 1) { "This theme version is not supported." }
            fun color(key: String): String { val v=j.getString(key); require(Regex("#[0-9a-fA-F]{6}").matches(v)) { "$key must be a six-digit hex colour." }; return v.uppercase() }
            fun number(key: String, default: Float, min: Float, max: Float): Float { val v=j.optDouble(key,default.toDouble()).toFloat(); require(v.isFinite() && v in min..max) { "Invalid $key." }; return v }
            fun choice(key: String,default: String,allowed: List<String>)=j.optString(key,default).also {require(it in allowed) {"Invalid $key."}}
            fun optionalColor(key: String,default: String)=if(j.has(key)) color(key) else default
            val bg=j.optString("background","static"); require(bg in backgrounds) { "Unknown background." }
            val name=j.optString("name","Custom").take(40)
            return ThemeSpec(name=name, accent=color("accent"), secondary=color("secondary"), background=bg,
                intensity=number("intensity",.45f,0f,1f), speed=number("speed",.35f,0f,1f), opacity=number("opacity",.94f,.5f,1f),
                radius=number("radius",18f,0f,28f).toInt(), reducedMotion=j.optBoolean("reducedMotion"), highContrast=j.optBoolean("highContrast"), lowPower=j.optBoolean("lowPower"),
                textScale=number("textScale",1f,.85f,1.4f), safeArea=number("safeArea",16f,0f,48f).toInt(),
                symbolSet=choice("symbolSet","mixed",symbolSets),symbolMotion=choice("symbolMotion","bounce",symbolMotions),symbolColors=choice("symbolColors","theme",symbolColorModes),
                symbolColor=optionalColor("symbolColor","#4DE4FF"),symbolSecondary=optionalColor("symbolSecondary","#B69AFF"),
                symbolCount=number("symbolCount",14f,4f,28f).toInt(),symbolSize=number("symbolSize",.5f,0f,1f),symbolGlow=number("symbolGlow",.65f,0f,1f),symbolOpacity=number("symbolOpacity",.85f,0f,1f),symbolRotation=number("symbolRotation",.35f,0f,1f),studio=j.optJSONObject("studio")?.let(StudioSpec::parse) ?: StudioSpec(),
                motionIntensity=number("motionIntensity",.75f,0f,1f),artworkScenes=j.optBoolean("artworkScenes",true),navigationSounds=j.optBoolean("navigationSounds",false))
        }
    }
}
