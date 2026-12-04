package org.retros.console.emulation.shaders

internal enum class ImageKind { SOURCE, ORIGINAL, HISTORY, PASS, FEEDBACK, LUT }
internal data class ImageRef(val kind: ImageKind,val index: Int = 0)

/** Resolves reflected, active variables once at link time. All pass indices here are zero-based. */
internal class ShaderBindings(private val preset: ShaderPreset,private val pass: Int) {
    private val slang = preset.isSlang

    fun texture(name: String): ImageRef {
        val lut = preset.luts.indexOfFirst { it.name==name }
        if (lut>=0) return ImageRef(ImageKind.LUT,lut)
        if (slang) {
            when (name) {
                "Source" -> return ImageRef(ImageKind.SOURCE)
                "Original","OriginalHistory0" -> return ImageRef(ImageKind.ORIGINAL)
            }
            suffix(name,"OriginalHistory")?.let { return history(it) }
            suffix(name,"PassOutput")?.let { return output(it) }
            suffix(name,"PassFeedback")?.let { return feedback(it) }
            suffix(name,"User")?.let { require(it in preset.luts.indices); return ImageRef(ImageKind.LUT,it) }
            for ((i,p) in preset.passes.withIndex()) {
                if (name in p.names) return output(i)
                if (p.names.any { name==it+"Feedback" }) return feedback(i)
            }
        } else {
            if (name=="Texture") return ImageRef(ImageKind.SOURCE)
            if (name=="OrigTexture") return ImageRef(ImageKind.ORIGINAL)
            if (name=="FeedbackTexture") return feedback(preset.feedbackPass)
            val base=name.removeSuffix("Texture")
            if (base=="Prev") return history(1)
            suffix(base,"Prev")?.let { require(it in 0..15); return history(it+1) }
            suffix(base,"PassPrev")?.let {
                if (it==pass+1) return ImageRef(ImageKind.ORIGINAL)
                return output(pass-it)
            }
            suffix(base,"Pass")?.let { return output(it-1) }
            val alias=preset.passes.indexOfFirst {base in it.names}
            if (alias>=0) return output(alias)
        }
        error("Unknown texture $name in pass ${pass+1}.")
    }

    fun size(name: String): ImageRef? {
        if (slang) {
            val match=numberedSize.matchEntire(name)
            if (match!=null) return texture(match.groupValues[1]+match.groupValues[2])
            return if(name.endsWith("Size") && name !in setOf("OutputSize","FinalViewportSize"))
                texture(name.removeSuffix("Size")) else null
        }
        if (name in setOf("TextureSize","InputSize")) return ImageRef(ImageKind.SOURCE)
        for (suffix in listOf("InputSize","TextureSize")) if(name.endsWith(suffix))
            return texture(name.removeSuffix(suffix)+"Texture")
        return null
    }
    private fun suffix(value:String,prefix:String)=if(value.startsWith(prefix))value.substring(prefix.length).toIntOrNull() else null
    private fun history(index:Int):ImageRef {
        require(index in 1..16) { "This preset exceeds the 16-frame history limit." }
        return ImageRef(ImageKind.HISTORY,index-1)
    }
    private fun output(index:Int):ImageRef {
        require(index in 0 until pass) { "Pass ${pass+1} reads an output that has not been rendered." }
        return ImageRef(ImageKind.PASS,index)
    }
    private fun feedback(index:Int):ImageRef {
        require(index in preset.passes.indices) { "This preset has no matching feedback pass." }
        return ImageRef(ImageKind.FEEDBACK,index)
    }
    companion object { private val numberedSize=Regex("""(PassOutput|PassFeedback|OriginalHistory|User)Size(\d+)""") }
}
