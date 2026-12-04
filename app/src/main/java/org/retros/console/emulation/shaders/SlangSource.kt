package org.retros.console.emulation.shaders

internal data class SlangSource(val vertex: String,val fragment: String,val name: String?,val format: String?) {
    companion object {
        private val directive = Regex("""^\s*#\s*pragma\s+(stage|name|alias|format|parameter)\b\s*(.*)$""")
        fun read(source: String): SlangSource {
            val vertex = StringBuilder()
            val fragment = StringBuilder()
            val stages = mutableSetOf<String>()
            var stage = ""
            var name: String? = null
            var format: String? = null
            for (line in source.lineSequence()) {
                val pragma = directive.matchEntire(line)
                if (pragma != null) {
                    val value = pragma.groupValues[2].substringBefore("//").trim()
                    when (pragma.groupValues[1]) {
                        "stage" -> { require(value=="vertex" || value=="fragment") { "Unsupported Slang stage $value." }; stage=value; stages+=value }
                        "name","alias" -> name=value
                        "format" -> format=value
                    }
                    continue
                }
                val text = if (line.trimStart().startsWith("#version")) {
                    line+"\n#define _HAS_FRAMETIME_UNIFORMS 1\n#define _HAS_ORIGINALASPECT_UNIFORMS 1"
                } else line
                if (stage!="fragment") vertex.appendLine(text)
                if (stage!="vertex") fragment.appendLine(text)
            }
            require(stages.size==2) { "Slang requires vertex and fragment stages." }
            return SlangSource(vertex.toString(),fragment.toString(),name,format)
        }
    }
}

internal object SlangCompiler {
    init { System.loadLibrary("retros_slang") }
    external fun compile(source: String,vertex: Boolean,version: Int): String
}
