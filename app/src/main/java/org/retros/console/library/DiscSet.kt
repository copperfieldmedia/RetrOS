package org.retros.console.library

/** Strict descriptor parsing for copying/deleting a set. Never follows outside its source. */
object DiscSet {
    val descriptors=setOf("cue","gdi","m3u")
    val companions=setOf("bin","img","raw","wav","flac","aif","aiff","iso","chd","cso","cue","gdi","cdi","m3u","rvz","gcm","wbfs")
    fun references(path: String,text: String): List<String> {
        require(text.length<=1024*1024) {"Disc descriptor is too large."}
        val content=text.removePrefix("\uFEFF")
        val raw=when(path.substringAfterLast('.').lowercase()) {
            "m3u"->content.lineSequence().map(String::trim).filter {it.isNotBlank() && !it.startsWith('#')}.toList()
            "cue"->Regex("(?im)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))").findAll(content).map {it.groupValues[1].ifEmpty {it.groupValues[2]}}.toList()
            "gdi"->{
                val lines=content.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
                val count=lines.firstOrNull()?.toIntOrNull();require(count!=null && count in 1..99 && lines.size==count+1) {"Invalid GDI track list."}
                lines.drop(1).map {line->
                    val match=Regex("^\\d+\\s+\\d+\\s+\\d+\\s+\\d+\\s+(?:\"([^\"]+)\"|(\\S+))\\s+\\d+\\s*$").matchEntire(line)
                    require(match!=null) {"Invalid GDI track."};match.groupValues[1].ifEmpty {match.groupValues[2]}
                }
            }
            else->return emptyList()
        }
        require(raw.isNotEmpty() && raw.size<=1024) {"Disc descriptor has no valid files."}
        val base=path.substringBeforeLast('/',"")
        return raw.map {ref ->
            val value=ref.replace('\\','/');require(!value.startsWith('/') && ':' !in value && value.none(Char::isISOControl)) {"Disc reference is outside this source."}
            val stack=if(base.isBlank())mutableListOf() else base.split('/').toMutableList()
            for(part in value.split('/'))when(part){"","."->Unit;".."->{require(stack.isNotEmpty()) {"Disc reference is outside this source."};stack.removeAt(stack.lastIndex)};else->stack+=part}
            val resolved=stack.joinToString("/");LibraryStorage.parts(resolved)
            require(stack.none(SystemFolders::excluded) && resolved.substringAfterLast('.').lowercase() in companions) {"Disc references a protected or unsupported file."}
            resolved
        }.distinct()
    }
}
