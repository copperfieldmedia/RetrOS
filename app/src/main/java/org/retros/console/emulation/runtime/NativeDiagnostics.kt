package org.retros.console.emulation.runtime

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.retros.console.emulation.catalog.boundedJsonObject
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/** Fixed outcomes deliberately exclude exceptions, messages, core logs and content identity. */
enum class NativeDiagnosticStatus { COMPLETED, FAILED, INTERRUPTED }

/**
 * Aggregate measurements only. durationMs is active gameplay time, excluding pauses.
 * FPS values summarize active gameplay; zero means no measured frames/sample.
 * audioUnderruns counts observed track underruns, accumulated across audio-track replacements.
 * deviceModel is Build.MODEL, never a device serial, user-assigned name or library identifier.
 */
data class NativeDiagnosticReport(
    val hostVersion: Int,
    val coreId: String,
    val coreVersion: String,
    val abi: String,
    val deviceModel: String,
    val durationMs: Long,
    val frames: Long,
    val fpsMin: Double,
    val fpsMax: Double,
    val fpsAverage: Double,
    val audioUnderruns: Long,
    val status: NativeDiagnosticStatus
)

/**
 * One bounded, atomically replaced FIFO. The native process is its writer; the main process
 * reads/exports validated snapshots. File locking also prevents AtomicFile recovery from
 * touching another process's in-progress transaction. No network or automatic export exists.
 */
class NativeDiagnostics(private val directory: File) {
    private val file = File(directory, "sessions.json")

    /** Disabled collection does not validate/read/create/write anything in the diagnostics store. */
    fun record(enabled: Boolean, report: NativeDiagnosticReport): Boolean {
        if (!enabled) return false
        val next = encodeReport(report)
        locked(create = true) {
            val reports = readLocked().takeLast(MAX_REPORTS - 1).map(::encodeReport) + next
            val bytes = document(reports).toString().toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_STORE_BYTES) { "Native diagnostics exceed the storage limit." }
            val atomic = AtomicFile(file)
            val output = atomic.startWrite()
            try { output.write(bytes); atomic.finishWrite(output) }
            catch (failure: Throwable) { atomic.failWrite(output); throw failure }
        }
        return true
    }

    fun read(): List<NativeDiagnosticReport> {
        if (!committed()) return emptyList()
        return locked(create = false) { readLocked() }
    }

    /** Canonical encoding of validated fields only; the caller chooses the SAF destination. */
    fun export(): ByteArray = document(read().map(::encodeReport)).toString().toByteArray(Charsets.UTF_8)

    private fun committed() = file.exists() || File(file.path + ".bak").exists()

    private fun readLocked(): List<NativeDiagnosticReport> {
        if (!committed()) return emptyList()
        return AtomicFile(file).openRead().use { input ->
            require(input.channel.size() in 1..MAX_STORE_BYTES.toLong()) { "Saved native diagnostics exceed the storage limit." }
            decode(NativeContent.readBounded(input, MAX_STORE_BYTES).toString(Charsets.UTF_8))
        }
    }

    private fun <T> locked(create: Boolean, action: () -> T): T = synchronized(processLock) {
        if (create) check(directory.mkdirs() || directory.isDirectory) { "Native diagnostics storage is unavailable." }
        RandomAccessFile(File(directory, "sessions.lock"), "rw").use { lock ->
            lock.channel.use { channel -> channel.lock().use { action() } }
        }
    }

    companion object {
        const val SETTING_KEY = "native.diagnostics.enabled"
        const val MAX_REPORTS = 20
        const val MAX_REPORT_BYTES = 2048
        const val MAX_STORE_BYTES = 65536
        private const val MAX_DURATION_MS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_COUNTER = 1_000_000_000L
        private val processLock = Any()
        private val ids = Regex("[a-z0-9][a-z0-9._-]{0,63}")
        private val versions = Regex("[0-9]+(?:\\.[0-9]+){0,3}(?:-[A-Za-z0-9.-]+)?(?:\\+[A-Za-z0-9.-]+)?")
        private val models = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} ._()\\-]{0,95}")
        private val abis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        private val fields = setOf("hostVersion", "coreId", "coreVersion", "abi", "deviceModel", "durationMs", "frames",
            "fpsMin", "fpsMax", "fpsAverage", "audioUnderruns", "status")

        fun enabled(settings: Map<String, String>): Boolean = settings[SETTING_KEY] == "true"

        private fun document(reports: List<JSONObject>) = JSONObject().put("schema", 1).put("reports", JSONArray(reports))

        private fun validate(report: NativeDiagnosticReport) {
            require(report.hostVersion in 1..100_000 && ids.matches(report.coreId) && report.coreVersion.length in 1..64 && versions.matches(report.coreVersion)) { "Invalid native diagnostics core metadata." }
            require(report.abi in abis && models.matches(report.deviceModel)) { "Invalid native diagnostics device metadata." }
            require(report.durationMs in 0..MAX_DURATION_MS && report.frames in 0..MAX_COUNTER && report.audioUnderruns in 0..MAX_COUNTER) { "Invalid native diagnostics counters." }
            require(listOf(report.fpsMin, report.fpsMax, report.fpsAverage).all { it.isFinite() && it in 0.0..1000.0 } &&
                report.fpsMin <= report.fpsMax && report.fpsAverage + .000001 >= report.fpsMin && report.fpsAverage <= report.fpsMax + .000001) { "Invalid native diagnostics frame rates." }
        }

        private fun encodeReport(report: NativeDiagnosticReport): JSONObject {
            validate(report)
            return JSONObject().put("hostVersion", report.hostVersion).put("coreId", report.coreId).put("coreVersion", report.coreVersion)
                .put("abi", report.abi).put("deviceModel", report.deviceModel).put("durationMs", report.durationMs).put("frames", report.frames)
                .put("fpsMin", report.fpsMin).put("fpsMax", report.fpsMax).put("fpsAverage", report.fpsAverage)
                .put("audioUnderruns", report.audioUnderruns).put("status", report.status.name.lowercase(Locale.ROOT)).also {
                    require(it.toString().toByteArray(Charsets.UTF_8).size <= MAX_REPORT_BYTES) { "Native diagnostics record exceeds its limit." }
                }
        }

        private fun decode(json: String): List<NativeDiagnosticReport> {
            try {
                val root = boundedJsonObject(json, MAX_STORE_BYTES)
                require(root.keys().asSequence().toSet() == setOf("schema", "reports") && whole(root, "schema", 1) == 1L) { "Unsupported native diagnostics format." }
                val entries = root.get("reports")
                require(entries is JSONArray && entries.length() <= MAX_REPORTS) { "Invalid native diagnostics report count." }
                return (0 until entries.length()).map { index ->
                    val row = entries.get(index)
                    require(row is JSONObject && row.keys().asSequence().toSet() == fields) { "Unexpected native diagnostics fields." }
                    require(row.toString().toByteArray(Charsets.UTF_8).size <= MAX_REPORT_BYTES) { "Native diagnostics record exceeds its limit." }
                    val status = NativeDiagnosticStatus.entries.firstOrNull { it.name.lowercase(Locale.ROOT) == text(row, "status") }
                        ?: throw IllegalArgumentException("Invalid native diagnostics outcome.")
                    NativeDiagnosticReport(whole(row, "hostVersion", 100_000).toInt(), text(row, "coreId"), text(row, "coreVersion"),
                        text(row, "abi"), text(row, "deviceModel"), whole(row, "durationMs", MAX_DURATION_MS), whole(row, "frames", MAX_COUNTER),
                        number(row, "fpsMin"), number(row, "fpsMax"), number(row, "fpsAverage"), whole(row, "audioUnderruns", MAX_COUNTER), status).also(::validate)
                }
            } catch (failure: JSONException) { throw IllegalArgumentException("Saved native diagnostics could not be verified.", failure) }
        }

        private fun text(row: JSONObject, key: String): String = row.get(key).also { require(it is String) { "Invalid native diagnostics metadata." } } as String
        private fun whole(row: JSONObject, key: String, maximum: Long): Long {
            val value = row.get(key)
            require(value is Int || value is Long) { "Invalid native diagnostics integer." }
            return (value as Number).toLong().also { require(it in 0..maximum) { "Invalid native diagnostics integer." } }
        }
        private fun number(row: JSONObject, key: String): Double {
            val value = row.get(key)
            require(value is Number) { "Invalid native diagnostics frame rate." }
            return value.toDouble()
        }
    }
}
