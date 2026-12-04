package org.retros.console.emulation.catalog

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.time.LocalDate

enum class CoreDistribution { BUNDLED, DOWNLOAD, SOURCE_ONLY }
enum class CompatibilityStatus { UNTESTED, PASSED, PARTIAL, FAILED }

data class CoreUpstream(val name: String, val url: String)
data class CoreFirmware(val id: String, val filename: String, val required: Boolean, val sha256: String?, val sizeBytes: Int? = null,
                        val alternateSha256: Set<String> = emptySet()) {
    fun acceptsHash(value: String) = sha256==null || value==sha256 || value in alternateSha256
}
data class CoreRollback(val supported: Boolean, val minimumVersion: String?)
data class CoreDeviceTest(
    val deviceId: String, val abi: String, val systemId: String, val backend: String,
    val hostVersion: Int, val status: CompatibilityStatus, val testedAt: String, val evidence: String
)

/** Declared capabilities are separate from both installed libraries and device test evidence. */
data class CoreDescriptor(
    val id: String, val displayName: String, val version: String, val commit: String,
    val upstream: CoreUpstream, val spdx: String, val distribution: CoreDistribution,
    val abis: Set<String>, val libraryName: String, val softwareBackends: Set<String>,
    val systems: Set<String>, val contentExtensions: Set<String>, val capabilities: Set<String>,
    val firmware: List<CoreFirmware>, val coreOptions: CoreOptionSchema,
    val minimumHostVersion: Int, val rollback: CoreRollback, val recommended: Boolean,
    val testedDevices: List<CoreDeviceTest>, val contentScope: String = "",
    val hardwareBackends: Set<String> = emptySet(), val minimumAndroidApi: Int = 26
) { val renderBackends: Set<String> get()=softwareBackends+hardwareBackends }

class CoreManifest private constructor(val schemaVersion: Int, val cores: List<CoreDescriptor>) {
    companion object {
        const val SCHEMA_VERSION = 1
        const val MAX_JSON_BYTES = 1_048_576
        private val identifiers = Regex("[a-z0-9][a-z0-9._-]{0,63}")
        private val versions = Regex("[0-9]+(?:\\.[0-9]+){0,3}(?:-[A-Za-z0-9.-]+)?(?:\\+[A-Za-z0-9.-]+)?")
        private val commits = Regex("[0-9a-f]{40}")
        private val libraries = Regex("lib[a-zA-Z0-9_]{1,100}\\.so")
        private val extensions = Regex("[a-z0-9]{1,16}")
        private val supportedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        private val supportedBackends = setOf("software-xrgb8888", "software-rgb565", "software-0rgb1555")
        private val knownCapabilities = setOf("video", "audio", "input", "analog-input", "save-ram", "rtc", "serialize", "reset", "cheats", "disk-control")

        fun parse(json: String): CoreManifest {
            try {
                val root = boundedJsonObject(json, MAX_JSON_BYTES)
                root.only("schemaVersion", "cores")
                require(root.integer("schemaVersion", 1, Int.MAX_VALUE) == SCHEMA_VERSION) { "Unsupported core manifest schema" }
                val cores = root.array("cores", 1, 128).objects().map(::descriptor)
                require(cores.map(CoreVersionPin::of).distinct().size == cores.size) { "Duplicate core version pin" }
                require(cores.map { it.libraryName }.distinct().size == cores.size) { "Each core build needs a distinct native library" }
                require(cores.groupBy { it.id }.values.all { versions -> versions.count { it.recommended } <= 1 }) { "Only one recommended build is allowed per core" }
                return CoreManifest(SCHEMA_VERSION, cores)
            } catch (failure: org.json.JSONException) {
                throw IllegalArgumentException("Invalid core manifest JSON", failure)
            }
        }

        private fun descriptor(json: JSONObject): CoreDescriptor {
            json.only("id", "displayName", "version", "commit", "upstream", "spdx", "distribution", "abis", "libraryName",
                "softwareBackends", "systems", "contentExtensions", "capabilities", "firmware", "coreOptions", "minimumHostVersion",
                "rollback", "recommended", "testedDevices", "contentScope", "hardwareBackends", "minimumAndroidApi")
            val id = json.text("id", 64).matching(identifiers, "core id")
            val version = json.text("version", 64).matching(versions, "core version")
            CoreVersions.compare(version, version)
            val commit = json.text("commit", 40).matching(commits, "core commit")
            val upstream = json.objectValue("upstream").let {
                it.only("name", "url")
                CoreUpstream(it.text("name", 128), it.text("url", 2048).also(::httpsUrl))
            }
            val spdx = json.text("spdx", 256).also(::validateSpdx)
            val distribution = when (json.text("distribution", 20)) {
                "bundled" -> CoreDistribution.BUNDLED
                "download" -> CoreDistribution.DOWNLOAD
                "source-only" -> CoreDistribution.SOURCE_ONLY
                else -> throw IllegalArgumentException("Unsupported core distribution")
            }
            val abis = json.strings("abis", 1, 4, 16).also { require(supportedAbis.containsAll(it)) { "Unsupported core ABI" } }
            val software = json.strings("softwareBackends", 0, 3, 32).also { require(supportedBackends.containsAll(it)) { "Unsupported software backend" } }
            val hardware = if(json.has("hardwareBackends"))json.strings("hardwareBackends",0,2,32).also {require(setOf("opengles3","vulkan").containsAll(it)) {"Unsupported hardware backend"}} else emptySet()
            val backends=software+hardware
            require(backends.isNotEmpty()) {"A core needs a video backend"}
            val systems = json.strings("systems", 1, 64, 64).also { values -> values.forEach { it.matching(identifiers, "system id") } }
            val content = json.strings("contentExtensions", 1, 64, 16).also { values -> values.forEach { it.matching(extensions, "content extension") } }
            val capabilities = json.strings("capabilities", 1, 16, 32).also { require(knownCapabilities.containsAll(it)) { "Unknown core capability" } }
            val firmware = json.array("firmware", 0, 32).objects().map {
                it.only("id", "filename", "required", "sha256", "sizeBytes", "alternateSha256")
                val filename = it.text("filename", 128)
                require(filename.matches(Regex("[A-Za-z0-9][A-Za-z0-9._ ()-]*"))) { "Firmware must use a plain filename" }
                CoreFirmware(it.text("id", 64).matching(identifiers, "firmware id"), filename, it.boolean("required"),
                    it.optionalText("sha256", 64)?.matching(Regex("[0-9a-f]{64}"), "firmware checksum"),
                    if (it.has("sizeBytes")) it.integer("sizeBytes", 1, 8 * 1024 * 1024) else null,
                    if(it.has("alternateSha256"))it.strings("alternateSha256",1,8,64).onEach { hash -> require(hash.matches(Regex("[0-9a-f]{64}")) && it.has("sha256")) } else emptySet())
            }
            require(firmware.map { it.id }.distinct().size == firmware.size && firmware.map { it.filename.lowercase(java.util.Locale.ROOT) }.distinct().size == firmware.size) { "Duplicate firmware entry" }
            val minimumHost = json.integer("minimumHostVersion", 1, 1_000_000)
            val rollback = json.objectValue("rollback").let {
                it.only("supported", "minimumVersion")
                val supported = it.boolean("supported")
                val minimum = it.optionalText("minimumVersion", 64)?.matching(versions, "rollback version")
                minimum?.let { value -> CoreVersions.compare(value, value) }
                require(supported == (minimum != null)) { "Rollback support requires an explicit minimum version" }
                CoreRollback(supported, minimum)
            }
            val tests = json.array("testedDevices", 0, 256).objects().map {
                it.only("deviceId", "abi", "systemId", "backend", "hostVersion", "status", "testedAt", "evidence")
                val status = when (it.text("status", 16)) {
                    "passed" -> CompatibilityStatus.PASSED
                    "partial" -> CompatibilityStatus.PARTIAL
                    "failed" -> CompatibilityStatus.FAILED
                    else -> throw IllegalArgumentException("A device test needs an observed result")
                }
                CoreDeviceTest(it.text("deviceId", 160), it.text("abi", 16).also { abi -> require(abi in abis) },
                    it.text("systemId", 64).also { system -> require(system in systems) },
                    it.text("backend", 32).also { backend -> require(backend in backends) },
                    it.integer("hostVersion", minimumHost, 1_000_000), status,
                    it.text("testedAt", 10).also { date -> require(runCatching { LocalDate.parse(date) }.isSuccess) { "Invalid test date" } },
                    it.text("evidence", 1024))
            }
            require(tests.map { listOf(it.deviceId, it.abi, it.systemId, it.backend, it.hostVersion.toString()) }.distinct().size == tests.size) { "Duplicate device test scope" }
            return CoreDescriptor(id, json.text("displayName", 128), version, commit, upstream, spdx, distribution,
                abis, json.text("libraryName", 128).matching(libraries, "native library"), software, systems, content, capabilities,
                firmware, CoreOptionSchema.parse(json.objectValue("coreOptions")), minimumHost, rollback,
                json.boolean("recommended"), tests, json.optionalText("contentScope", 512).orEmpty(),hardware,
                if(json.has("minimumAndroidApi"))json.integer("minimumAndroidApi",26,100) else 26)
        }

        private fun httpsUrl(value: String) {
            val uri = runCatching { URI(value) }.getOrNull()
            require(uri != null && uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null) { "Upstream must be an HTTPS URL" }
        }

        /** This bounded SPDX expression subset accepts IDs, AND/OR and parentheses, not arbitrary licence prose. */
        private fun validateSpdx(value: String) {
            val acceptedIds = setOf("MIT", "MIT-0", "Unlicense", "CC0-1.0", "BSD-2-Clause", "BSD-3-Clause", "Apache-2.0", "ISC", "Zlib",
                "GPL-2.0-only", "GPL-2.0-or-later", "GPL-3.0-only", "GPL-3.0-or-later",
                "LGPL-2.1-only", "LGPL-2.1-or-later", "LGPL-3.0-only", "LGPL-3.0-or-later", "MPL-2.0",
                "LicenseRef-Public-Domain", "LicenseRef-Gary-S-Brown-CRC32")
            val tokens = Regex("[A-Za-z0-9][A-Za-z0-9.+-]*|[()]").findAll(value).map { it.value }.toList()
            require(tokens.joinToString("") == value.filterNot(Char::isWhitespace) && tokens.size in 1..63) { "Invalid SPDX expression" }
            var depth = 0
            var needsLicense = true
            for (token in tokens) {
                when (token) {
                    "(" -> { require(needsLicense && ++depth <= 8); needsLicense = true }
                    ")" -> { require(!needsLicense && depth-- > 0) }
                    "AND", "OR" -> { require(!needsLicense); needsLicense = true }
                    else -> { require(needsLicense && token in acceptedIds) { "SPDX identifier needs catalogue support" }; needsLicense = false }
                }
            }
            require(!needsLicense && depth == 0) { "Invalid SPDX expression" }
        }
    }
}

internal fun boundedJsonObject(json: String, maxBytes: Int): JSONObject {
    require(json.length <= maxBytes && json.toByteArray(Charsets.UTF_8).size <= maxBytes) { "Catalogue JSON is too large" }
    var depth = 0
    var quoted = false
    var escaped = false
    for (character in json) {
        if (quoted) {
            if (escaped) escaped = false
            else if (character == '\\') escaped = true
            else if (character == '"') quoted = false
        } else when (character) {
            '"' -> quoted = true
            '{', '[' -> require(++depth <= 16) { "Catalogue JSON nesting exceeds its limit" }
            '}', ']' -> require(--depth >= 0) { "Invalid catalogue JSON nesting" }
        }
    }
    require(depth == 0 && !quoted) { "Incomplete catalogue JSON" }
    val parser = JSONTokener(json)
    val root = parser.nextValue()
    require(root is JSONObject && parser.nextClean() == '\u0000') { "Expected one catalogue JSON object" }
    return root
}

internal fun JSONObject.only(vararg allowed: String) {
    val keys = keys()
    while (keys.hasNext()) require(keys.next() in allowed) { "Unknown manifest field" }
}
internal fun JSONObject.text(key: String, max: Int): String {
    val value = get(key)
    require(value is String && value.isNotBlank() && value.length <= max && value.none { it.code < 32 || it.code == 127 }) { "Invalid $key" }
    return value
}
internal fun JSONObject.optionalText(key: String, max: Int): String? = if (has(key)) text(key, max) else null
internal fun JSONObject.boolean(key: String): Boolean {
    val value = get(key)
    require(value is Boolean) { "Invalid $key" }
    return value
}
internal fun JSONObject.integer(key: String, min: Int, max: Int): Int {
    val value = get(key)
    require(value is Int || value is Long) { "Invalid $key" }
    val number = (value as Number).toLong()
    require(number in min.toLong()..max.toLong()) { "Invalid $key" }
    return number.toInt()
}
internal fun JSONObject.objectValue(key: String): JSONObject = get(key).also { require(it is JSONObject) { "Invalid $key" } } as JSONObject
internal fun JSONObject.array(key: String, min: Int, max: Int): JSONArray {
    val value = get(key)
    require(value is JSONArray && value.length() in min..max) { "Invalid $key" }
    return value
}
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { index -> get(index).also { require(it is JSONObject) { "Expected an object" } } as JSONObject }
internal fun JSONObject.strings(key: String, min: Int, max: Int, maxLength: Int): Set<String> {
    val array = array(key, min, max)
    val result = (0 until array.length()).map { index ->
        val value = array.get(index)
        require(value is String && value.isNotBlank() && value.length <= maxLength && value.none { it.code < 32 || it.code == 127 }) { "Invalid $key" }
        value
    }
    require(result.distinct().size == result.size) { "Duplicate $key" }
    return result.toSet()
}
internal fun String.matching(pattern: Regex, description: String): String = also { require(matches(pattern)) { "Invalid $description" } }
