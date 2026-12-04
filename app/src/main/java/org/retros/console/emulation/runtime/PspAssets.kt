package org.retros.console.emulation.runtime

import android.content.Context
import java.io.File

/** Immutable upstream system resources, extracted into a versioned app-private folder. */
internal object PspAssets {
    private const val PIN="96a3b9134c58dc2760afe3b9f7fe12bd8efe0580"
    @Synchronized fun prepare(context: Context): File {
        val root=File(context.filesDir,"native-system/ppsspp-$PIN")
        val ready=File(root,".complete")
        val manifest=context.assets.open("ppsspp-system-manifest.json").use {NativeContent.readBounded(it,2*1024*1024)}
        val revision=PIN+":"+digest(manifest)
        if(ready.isFile && ready.readText()==revision)return root
        check(root.mkdirs() || root.isDirectory)
        val inventory=org.json.JSONObject(manifest.toString(Charsets.UTF_8))
        require(inventory.getString("commit")==PIN)
        val files=inventory.getJSONObject("files");require(files.length() in 1..20000)
        val allowed=files.keys().asSequence().toSet()
        var total=0L;val seen=mutableSetOf<String>()
        java.util.zip.ZipInputStream(context.assets.open("ppsspp-system.zip")).use {zip->
            while(true) {
                val entry=zip.nextEntry ?: break
                val name=entry.name;require(name.length<=512 && !entry.isDirectory && name in allowed && seen.add(name))
                require(!name.startsWith('/') && '\\' !in name && ':' !in name && name.split('/').none {it==".." || it.isBlank()})
                val target=File(root,name);require(target.canonicalPath.startsWith(root.canonicalPath+File.separator))
                val bytes=NativeContent.readBounded(zip,16*1024*1024);total+=bytes.size;require(total<=128L*1024*1024)
                require(digest(bytes)==files.getString(name)) {"A PPSSPP system resource failed verification."}
                target.parentFile!!.mkdirs();SessionStorage.atomic(target,bytes);zip.closeEntry()
            }
        }
        require(seen.size==files.length()) {"PPSSPP system resources are incomplete."}
        SessionStorage.atomic(ready,revision.toByteArray());return root
    }
}
