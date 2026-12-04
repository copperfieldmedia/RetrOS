package org.retros.console.emulation.runtime

import android.util.AtomicFile
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest

internal fun digest(bytes: ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
internal fun storageKey(value: String)=digest(value.toByteArray(Charsets.UTF_8))

/** Only the native owner thread writes these files. Metadata/credentials stores are never opened. */
class SessionStorage(root: File, val gameId: String, val coreId: String, val coreVersion: String,
    val abi: String=android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",val commit: String="unknown",val contentHash: String="unknown") {
    val directory=File(File(File(root,storageKey(gameId)),storageKey(coreId)),storageKey(contentHash)).apply {check(mkdirs() || isDirectory)}
    private val states=File(directory,storageKey("$coreVersion:$abi:$commit")).apply {check(mkdirs() || isDirectory)}
    private val battery=File(directory,"battery.rsave")
    data class Restored(val bytes: ByteArray,val fromBackup: Boolean)
    private data class Battery(val payloads: Map<String,ByteArray>,val fromBackup: Boolean)

    private fun file(kind: String,slot: Int=0): File {
        require(kind in KINDS);require(slot in 0 until StateGallery.SLOT_COUNT)
        return if(kind=="state")File(states,"state-$slot.rsave") else File(directory,"$kind.rsave")
    }

    internal fun previewForPayload(payload: ByteArray): IntArray = runCatching {
        val image=File(states,"preview-${digest(payload)}.png")
        require(image.length() in 1..1024*1024)
        val bounds=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
        android.graphics.BitmapFactory.decodeFile(image.path,bounds)
        require(bounds.outWidth in 1..320 && bounds.outHeight in 1..4096)
        val bitmap=requireNotNull(android.graphics.BitmapFactory.decodeFile(image.path))
        try {
            val pixels=IntArray(bitmap.width*bitmap.height)
            bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            intArrayOf(bitmap.width,bitmap.height)+pixels
        } finally {bitmap.recycle()}
    }.getOrDefault(intArrayOf())

    fun write(kind: String,payload: ByteArray,slot: Int=0) {
        val target=file(kind,slot)
        require(payload.size in 1..payloadLimit(kind))
        if(kind in BATTERY_KINDS) {
            // Updating one memory region preserves the other region from the same snapshot.
            commitBattery(readBattery().payloads + (kind to payload))
        } else {
            val encoded=encode(kind,payload)
            preservePrimary(target,MAX_SAVE_BYTES) {decode(it,kind,false)}
            atomic(target,encoded)
        }
    }

    fun read(kind: String,slot: Int=0): Restored? {
        val target=file(kind,slot)
        if(kind in BATTERY_KINDS) {
            val restored=readBattery()
            return restored.payloads[kind]?.let {Restored(it,restored.fromBackup)}
        }
        return readRecord(target,kind)
    }

    private fun readRecord(target: File,kind: String): Restored? {
        val previous=File(target.path+".previous")
        if(!stored(target) && !stored(previous))return null
        runCatching {decode(readEncoded(target,MAX_SAVE_BYTES),kind,false)}.getOrNull()?.let {return Restored(it,false)}
        runCatching {decode(readEncoded(previous,MAX_SAVE_BYTES),kind,false)}.getOrNull()?.let {return Restored(it,true)}
        throw IOException("The save and its previous copy could not be verified. Your files have been kept.")
    }

    fun stateExists(slot: Int)=stored(file("state",slot))
    fun saveState(slot: Int,payload: ByteArray,preview: IntArray,title: String) {
        write("state",payload,slot)
        // A missing/failed preview must never undo a safely committed emulator state.
        runCatching {StateGallery.record(file("state",slot),preview,title)}
    }

    fun export(kind: String,slot: Int=0): ByteArray {
        val restored=read(kind,slot) ?: throw IOException("No saved $kind is available.")
        return encode(kind,restored.bytes)
    }

    /** Only an explicit import may rebind a save to a new local library ID. */
    fun import(kind: String,encoded: ByteArray,slot: Int=0) {
        file(kind,slot) // Validate the destination before decoding or writing anything.
        write(kind,decode(encoded,kind,true),slot)
    }

    /** The bundle is a bounded, uncompressed format with only RAM/RTC records and no paths. */
    fun exportBattery(): ByteArray {
        val payloads=readBattery().payloads
        if(payloads.isEmpty())throw IOException("No battery save is available.")
        return encodeBattery(payloads)
    }

    /** Validate every record before returning any payload; this method never touches storage. */
    fun decodeBattery(encoded: ByteArray): Map<String,ByteArray> = decodeBattery(encoded,true)

    /** Convenience for offline imports. A running session should decode, validate/apply, then commit. */
    fun importBattery(encoded: ByteArray): Map<String,ByteArray> {
        val payloads=decodeBattery(encoded)
        commitBattery(payloads)
        return payloads
    }

    /**
     * Replace the complete battery snapshot in one AtomicFile commit. Omitted regions are absent
     * in the new snapshot, never taken from an older file. Normal single-region writes merge first.
     * The caller owns core-memory validation/rollback; no native execution occurs in this class.
     */
    fun commitBattery(payloads: Map<String,ByteArray>) {
        val snapshot=checkedPayloads(payloads)
        val encoded=encodeBattery(snapshot)
        val previous=File(battery.path+".previous")
        if(stored(battery) || stored(previous)) {
            // A corrupt primary must never replace a valid previous pair.
            preservePrimary(battery,MAX_BATTERY_BYTES) {decodeBattery(it,false)}
        } else {
            // Migrate legacy single-region saves without deleting the originals. A valid legacy
            // pair becomes the previous snapshot before the first canonical pair is committed.
            runCatching {readLegacyBattery().payloads}.getOrNull()?.takeIf {it.isNotEmpty()}?.let {
                atomic(previous,encodeBattery(it))
            }
        }
        atomic(battery,encoded)
    }

    private fun readBattery(): Battery {
        val previous=File(battery.path+".previous")
        if(!stored(battery) && !stored(previous))return readLegacyBattery()
        runCatching {decodeBattery(readEncoded(battery,MAX_BATTERY_BYTES),false)}.getOrNull()?.let {return Battery(it,false)}
        runCatching {decodeBattery(readEncoded(previous,MAX_BATTERY_BYTES),false)}.getOrNull()?.let {return Battery(it,true)}
        throw IOException("The battery save and its previous copy could not be verified. Your files have been kept.")
    }

    private fun readLegacyBattery(): Battery {
        val restored=BATTERY_KINDS.mapNotNull {kind ->readRecord(file(kind),kind)?.let {kind to it}}.toMap()
        return Battery(restored.mapValues {it.value.bytes},restored.values.any {it.fromBackup})
    }

    private fun encodeBattery(payloads: Map<String,ByteArray>): ByteArray {
        validatePayloads(payloads)
        return ByteArrayOutputStream().use {output ->
            DataOutputStream(output).use {data ->
                data.writeInt(BATTERY_MAGIC)
                data.writeInt(payloads.size)
                for((index,kind) in BATTERY_KINDS.withIndex())payloads[kind]?.let {payload ->
                    val encoded=encode(kind,payload)
                    data.writeByte(index)
                    data.writeInt(encoded.size)
                    data.write(encoded)
                }
            }
            output.toByteArray().also {require(it.size<=MAX_BATTERY_BYTES)}
        }
    }

    private fun decodeBattery(encoded: ByteArray,allowRebind: Boolean): Map<String,ByteArray> {
        require(encoded.size in 14..MAX_BATTERY_BYTES) {"Battery backup exceeds its limit."}
        return DataInputStream(ByteArrayInputStream(encoded)).use {input ->
            require(input.readInt()==BATTERY_MAGIC) {"Unsupported battery backup format."}
            val count=input.readInt()
            require(count in 1..BATTERY_KINDS.size) {"Invalid battery record count."}
            val result=linkedMapOf<String,ByteArray>()
            var total=0L
            repeat(count) {
                require(input.available()>=5) {"Incomplete battery backup."}
                val kind=BATTERY_KINDS.getOrNull(input.readUnsignedByte())
                    ?: throw IllegalArgumentException("Unknown battery record.")
                require(kind !in result) {"Duplicate battery record."}
                val length=input.readInt()
                require(length in 9..MAX_SAVE_BYTES && length<=input.available()) {"Invalid battery record length."}
                val record=ByteArray(length).also(input::readFully)
                val payload=decode(record,kind,allowRebind)
                total+=payload.size
                require(total<=MAX_BYTES) {"Battery payloads exceed their combined limit."}
                result[kind]=payload
            }
            require(input.available()==0) {"Unexpected data after battery backup."}
            result.toMap()
        }
    }

    private fun checkedPayloads(payloads: Map<String,ByteArray>): Map<String,ByteArray> {
        validatePayloads(payloads)
        return payloads.mapValues {it.value.copyOf()}
    }

    private fun validatePayloads(payloads: Map<String,ByteArray>) {
        require(payloads.size in 1..BATTERY_KINDS.size && payloads.keys.all {it in BATTERY_KINDS}) {"Invalid battery payloads."}
        require(payloads.values.all {it.size in 1..MAX_BYTES} && payloads.values.sumOf {it.size.toLong()}<=MAX_BYTES) {
            "Battery payloads exceed their combined limit."
        }
    }

    private fun encode(kind: String,payload: ByteArray): ByteArray {
        val header=JSONObject().put("schema",1).put("game",storageKey(gameId)).put("core",coreId).put("version",coreVersion).put("abi",abi).put("commit",commit).put("content",contentHash)
            .put("kind",kind).put("bytes",payload.size).put("sha256",digest(payload)).toString().toByteArray(Charsets.UTF_8)
        require(header.size in 1..MAX_HEADER_BYTES) {"Save metadata exceeds its limit."}
        return ByteArrayOutputStream(header.size+payload.size+8).use {out->DataOutputStream(out).use {it.writeInt(MAGIC);it.writeInt(header.size);it.write(header);it.write(payload)};out.toByteArray()}
    }

    private fun decode(encoded: ByteArray,kind: String,allowRebind: Boolean): ByteArray {
        require(encoded.size in 9..MAX_SAVE_BYTES) {"Save exceeds its limit."}
        return DataInputStream(ByteArrayInputStream(encoded)).use {input ->
            require(input.readInt()==MAGIC) {"Unsupported save format."}
            val length=input.readInt();require(length in 1..MAX_HEADER_BYTES && length<input.available()) {"Invalid save header."}
            val header=JSONObject(String(ByteArray(length).also(input::readFully),Charsets.UTF_8))
            require(header.keys().asSequence().toSet()==HEADER_KEYS) {"Invalid save metadata."}
            require(header.get("schema")==1 && header.get("core")==coreId && header.get("kind")==kind) {"This save belongs to a different core or save type."}
            require(header.get("content")==contentHash) {"This save belongs to different game content. Existing saves have been kept."}
            val sameLocalGame=header.get("game")==storageKey(gameId)
            val canRebind=allowRebind && SHA256.matches(contentHash) && header.get("game") is String && SHA256.matches(header.getString("game"))
            require(sameLocalGame || canRebind) {"This save belongs to a different game. A verified content hash is required to import it here."}
            if(kind=="state")require(header.get("version")==coreVersion && header.get("abi")==abi && header.get("commit")==commit) {"This state needs the same core build and processor ABI that created it."}
            val size=header.get("bytes")
            require(size is Int && size in 1..payloadLimit(kind) && size==input.available()) {"Incomplete save file."}
            val payload=ByteArray(size).also(input::readFully)
            require(digest(payload)==header.get("sha256")) {"Save checksum mismatch."};payload
        }
    }

    private fun payloadLimit(kind: String)=if(kind=="state" && coreId=="azahar")MAX_3DS_STATE_BYTES else MAX_BYTES

    private fun preservePrimary(target: File,limit: Int,validate: (ByteArray)->Unit) {
        if(stored(target))runCatching {readEncoded(target,limit).also(validate)}.getOrNull()?.let {
            atomic(File(target.path+".previous"),it)
        }
    }

    // AtomicFile.openRead also recovers an interrupted legacy .bak transaction. A .new file
    // without a committed base is not a save and is never treated as an importable snapshot.
    private fun stored(target: File)=target.exists() || File(target.path+".bak").exists()
    private fun readEncoded(target: File,limit: Int): ByteArray = AtomicFile(target).openRead().use {
        require(it.channel.size() in 9..limit.toLong()) {"Save exceeds its limit."}
        NativeContent.readBounded(it,limit)
    }

    companion object {
        const val MAX_BYTES=32*1024*1024
        private const val MAX_HEADER_BYTES=4096
        private const val MAX_3DS_STATE_BYTES=128*1024*1024
        const val MAX_SAVE_BYTES=MAX_3DS_STATE_BYTES+MAX_HEADER_BYTES+8
        const val MAX_BATTERY_BYTES=MAX_BYTES+2*(MAX_HEADER_BYTES+13)+8
        private const val MAGIC=0x52545331
        private const val BATTERY_MAGIC=0x52544231
        private val KINDS=setOf("ram","rtc","state")
        private val BATTERY_KINDS=listOf("ram","rtc")
        private val SHA256=Regex("[a-f0-9]{64}")
        private val HEADER_KEYS=setOf("schema","game","core","version","abi","commit","content","kind","bytes","sha256")
        internal fun atomic(target: File,bytes: ByteArray) {
            val file=AtomicFile(target);val stream=file.startWrite()
            try{stream.write(bytes);file.finishWrite(stream)}catch(e: Throwable){file.failWrite(stream);throw e}
        }
    }
}
