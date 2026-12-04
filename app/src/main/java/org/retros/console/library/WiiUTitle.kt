package org.retros.console.library

import java.util.Locale

/** The libraries inside code/content/meta and the files next to title.tmd form a single game. */
object WiiUTitle {
    val formats=setOf("wua","wud","wux","iso","rpx","elf","tmd")
    private val packageFiles=setOf("tmd","app","h3","tik","cert")
    private val layout=setOf("code","content","meta")
    fun resourceFolder(parts: List<String>): Boolean = parts.size>=2 && SystemFolders.system(parts.first())=="wiiu" &&
        parts.drop(1).any { it.lowercase(Locale.ROOT) in layout }
    fun displayTitle(path: String,fallback: String): String {
        val parts=path.split('/')
        val title=when {
            parts.last().endsWith(".rpx",true) && parts.dropLast(1).lastOrNull().equals("code",true)->parts.dropLast(2).lastOrNull()
            parts.last().equals("title.tmd",true)->parts.dropLast(1).lastOrNull()
            else->null
        }
        return title?.takeUnless {SystemFolders.system(it)=="wiiu"} ?: fallback
    }
    fun transferFile(parts: List<String>): Boolean {
        if(parts.size<3 || SystemFolders.system(parts.first())!="wiiu")return false
        val name=parts.last().lowercase(Locale.ROOT)
        return !name.startsWith('.') && name!="keys.txt" && (resourceFolder(parts.dropLast(1)) ||
            name.matches(Regex("[0-9a-f]{8}\\.(app|h3)|title\\.(tik|cert|tmd)")))
    }
    fun launcher(path: String): Boolean {
        val parts=path.lowercase(Locale.ROOT).split('/')
        val ext=parts.last().substringAfterLast('.',"")
        return ext in formats && (ext!="tmd" || parts.last()=="title.tmd") &&
            parts.dropLast(1).none {it in setOf("content","meta")}
    }
    fun companions(path: String, files: Collection<String>): List<String> {
        val parts=path.lowercase(Locale.ROOT).split('/')
        val ext=parts.last().substringAfterLast('.',"")
        val parent=parts.dropLast(1)
        return when {
            ext=="tmd" -> files.filter {file->
                val p=file.lowercase(Locale.ROOT).split('/')
                p.dropLast(1)==parent && p.last().substringAfterLast('.',"") in packageFiles
            }
            ext=="rpx" && parent.lastOrNull()=="code" -> files.filter {file->
                val p=file.lowercase(Locale.ROOT).split('/');val title=parent.dropLast(1)
                p.take(title.size)==title && p.getOrNull(title.size) in layout
            }
            else -> listOf(path)
        }
    }
}
