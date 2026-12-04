package org.retros.console.emulation.runtime

import android.graphics.Bitmap
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File

/** A catalogue reads only bounded headers, never deserializes emulator data on the UI thread. */
data class SavedState(
    val slot: Int, val coreId: String, val version: String, val commit: String, val abi: String,
    val contentHash: String, val title: String, val savedAt: Long, val sizeBytes: Long,
    val preview: File?, internal val file: File
) {
    val identity get() = "$coreId:${file.parentFile?.name}:$slot:$contentHash"
    fun request() = JSONObject().put("slot",slot).put("core",coreId).put("version",version)
        .put("commit",commit).put("abi",abi).put("content",contentHash).toString()
}

object StateGallery {
    const val RESUME_SLOT=99
    const val SLOT_COUNT=100
    private val hash=Regex("[a-f0-9]{64}")
    private val filename=Regex("state-(\\d{1,2})\\.rsave")

    fun list(root: File,gameId: String): List<SavedState> {
        val game=File(root,storageKey(gameId))
        if(!game.isDirectory)return emptyList()
        return game.listFiles().orEmpty().filter {it.isDirectory && hash.matches(it.name)}.take(64).flatMap {core ->
            core.listFiles().orEmpty().filter {it.isDirectory && hash.matches(it.name)}.take(64).flatMap {content ->
                content.listFiles().orEmpty().filter {it.isDirectory && hash.matches(it.name)}.take(64).flatMap {build ->
                    build.listFiles().orEmpty().map {it.name.removeSuffix(".previous")}
                        .filter {filename.matches(it)}.distinct().take(SLOT_COUNT).mapNotNull {read(File(build,it),gameId)}
                }
            }
        }.sortedByDescending {it.savedAt}
    }

    internal fun header(file: File): JSONObject = DataInputStream(file.inputStream().buffered()).use {input ->
        require(file.length() in 9..SessionStorage.MAX_SAVE_BYTES.toLong())
        require(input.readInt()==0x52545331)
        val size=input.readInt();require(size in 1..4096)
        JSONObject(String(ByteArray(size).also(input::readFully),Charsets.UTF_8))
    }
    private fun read(file: File,gameId: String): SavedState? = runCatching {
        val slot=filename.matchEntire(file.name)!!.groupValues[1].toInt();require(slot in 0 until SLOT_COUNT)
        val source=if(runCatching {header(file)}.isSuccess)file else File(file.path+".previous")
        val h=header(source)
        require(h.getInt("schema")==1 && h.getString("kind")=="state" && h.getString("game")==storageKey(gameId))
        require(hash.matches(h.getString("sha256")) && hash.matches(h.getString("content")))
        val sidecar=File(file.path+".json")
        val meta=runCatching {require(sidecar.length() in 1..8192);JSONObject(sidecar.readText())}.getOrNull()
            ?.takeIf {it.optString("sha256")==h.getString("sha256")}
        val image=(meta?.optString("preview") ?: if(source!=file)"preview-${h.getString("sha256")}.png" else null)?.takeIf {it=="preview-${h.getString("sha256")}.png"}
            ?.let {File(file.parentFile,it)}?.takeIf {it.isFile && it.length() in 1..1024*1024}
        SavedState(slot,h.getString("core"),h.getString("version"),h.getString("commit"),h.getString("abi"),h.getString("content"),
            meta?.optString("title")?.take(80)?.takeIf {it.isNotBlank()} ?: if(slot==RESUME_SLOT)"Resume" else "State ${slot+1}",
            meta?.optLong("savedAt")?.takeIf {it>0} ?: source.lastModified(),h.getLong("bytes"),image,file)
    }.getOrNull()

    internal fun record(file: File,pixels: IntArray,title: String) {
        val h=header(file);val checksum=h.getString("sha256")
        var preview=""
        if(pixels.size>=3) {
            val w=pixels[0];val height=pixels[1]
            require(w in 1..320 && height in 1..4096 && pixels.size==2+w*height)
            val bitmap=Bitmap.createBitmap(pixels,2,w,w,height,Bitmap.Config.ARGB_8888)
            try {
                val bytes=ByteArrayOutputStream().use {out->check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));out.toByteArray()}
                require(bytes.size<=1024*1024)
                preview="preview-$checksum.png"
                SessionStorage.atomic(File(file.parentFile,preview),bytes)
            } finally {bitmap.recycle()}
        }
        val meta=JSONObject().put("schema",1).put("sha256",checksum).put("title",title.trim().take(80))
            .put("savedAt",System.currentTimeMillis()).put("preview",preview)
        SessionStorage.atomic(File(file.path+".json"),meta.toString().toByteArray())
        removeUnusedPreviews(file.parentFile!!)
    }

    /** Call only off the UI thread and while that game's core is not writing saves. */
    fun rename(state: SavedState,title: String) {
        require(title.isNotBlank() && title.length<=80)
        val h=runCatching {header(state.file)}.getOrElse {header(File(state.file.path+".previous"))}
        val meta=JSONObject().put("schema",1).put("sha256",h.getString("sha256")).put("title",title.trim())
            .put("savedAt",state.savedAt).put("preview",state.preview?.name.orEmpty())
        SessionStorage.atomic(File(state.file.path+".json"),meta.toString().toByteArray())
    }
    fun delete(state: SavedState) {
        // Only names derived from the validated state file; never delete another slot's preview.
        listOf("", ".previous", ".bak", ".new", ".json", ".json.bak", ".json.new").forEach {suffix ->
            File(state.file.path+suffix).let {if(it.exists())check(it.delete()) {"The state could not be removed."}}
        }
        removeUnusedPreviews(state.file.parentFile!!)
    }
    private fun removeUnusedPreviews(directory: File) {
        val files=directory.listFiles().orEmpty()
        val referenced=files.filter {filename.matches(it.name) || (it.name.endsWith(".previous") && filename.matches(it.name.removeSuffix(".previous")))}
            .mapNotNull {runCatching {"preview-${header(it).getString("sha256")}.png"}.getOrNull()}.toSet()
        files.filter {Regex("preview-[a-f0-9]{64}\\.png").matches(it.name) && it.name !in referenced}.forEach {it.delete()}
    }
}
