package org.retros.console.emulation.catalog

import org.json.JSONArray
import org.json.JSONObject

data class CoreVersionPin(val coreId: String, val version: String, val commit: String) {
    init {
        require(coreId.matches(Regex("[a-z0-9][a-z0-9._-]{0,63}")))
        CoreVersions.compare(version, version)
        require(commit.matches(Regex("[0-9a-f]{40}")))
    }
    companion object { fun of(core: CoreDescriptor) = CoreVersionPin(core.id, core.version, core.commit) }
}

data class CoreProvisionEntry(val active: CoreVersionPin, val enabled: Boolean, val rollback: CoreVersionPin? = null) {
    init { require(rollback == null || (rollback.coreId == active.coreId && rollback != active)) }
}

/** No save, ROM or firmware paths: provisioning only changes enabled, pinned core selection metadata. */
class CoreProvisionState private constructor(val revision: Long, entries: Map<String, CoreProvisionEntry>) {
    init {
        require(revision >= 0 && entries.size <= 128)
        require(entries.all { (key, entry) -> key == entry.active.coreId })
    }
    private val stored = entries.toMap()
    val entries: Map<String, CoreProvisionEntry> get() = stored.toMap()
    fun encode(): String = JSONObject().put("schemaVersion", 1).put("revision", revision)
        .put("entries", JSONArray(stored.toSortedMap().values.map { entry ->
            JSONObject().put("active", entry.active.json()).put("enabled", entry.enabled).apply { entry.rollback?.let { put("rollback", it.json()) } }
        })).toString()

    internal fun next(entries: Map<String, CoreProvisionEntry>): CoreProvisionState {
        require(revision < Long.MAX_VALUE) { "Provisioning revision exhausted" }
        return CoreProvisionState(revision + 1, entries)
    }

    companion object {
        fun empty() = CoreProvisionState(0, emptyMap())
        fun parse(json: String): CoreProvisionState {
            try {
                val root = boundedJsonObject(json, 262_144)
                root.only("schemaVersion", "revision", "entries")
                require(root.integer("schemaVersion", 1, Int.MAX_VALUE) == 1) { "Unsupported provision state schema" }
                val revision = root.get("revision")
                require((revision is Int || revision is Long) && (revision as Number).toLong() >= 0) { "Invalid provisioning revision" }
                val entries = root.array("entries", 0, 128).objects().map { value ->
                    value.only("active", "enabled", "rollback")
                    CoreProvisionEntry(value.objectValue("active").pin(), value.boolean("enabled"), if (value.has("rollback")) value.objectValue("rollback").pin() else null)
                }
                require(entries.map { it.active.coreId }.distinct().size == entries.size) { "Duplicate provisioned core" }
                return CoreProvisionState((revision as Number).toLong(), entries.associateBy { it.active.coreId })
            } catch (failure: org.json.JSONException) {
                throw IllegalArgumentException("Invalid core provisioning snapshot", failure)
            }
        }
    }
}

sealed interface CoreProvisionOperation {
    data class Activate(val pin: CoreVersionPin) : CoreProvisionOperation
    data class Disable(val coreId: String) : CoreProvisionOperation
    data class Rollback(val coreId: String) : CoreProvisionOperation
    data class UseBundledDefault(val coreId: String) : CoreProvisionOperation
}

data class CoreProvisionCandidate(val core: CoreDescriptor, val packaged: PackagedCore)
data class CoreProvisionStatus(val entry: CoreProvisionEntry, val available: Boolean, val issue: String?)
class CoreProvisionPlan internal constructor(
    val operation: CoreProvisionOperation, val nextState: CoreProvisionState,
    internal val expectedSnapshot: String
)

/** Caller persists commit() within its existing settings transaction. No files are installed or removed. */
class CoreProvisioner(candidates: List<CoreProvisionCandidate>, private val hostVersion: Int, private val abi: String) {
    private val availableVersions = candidates.associateBy { CoreVersionPin.of(it.core) }
    init {
        require(hostVersion in 1..1_000_000)
        require(candidates.map { CoreVersionPin.of(it.core) }.distinct().size == candidates.size) { "Duplicate packaged core version" }
    }

    fun prepare(state: CoreProvisionState, operation: CoreProvisionOperation): CoreProvisionPlan {
        val next = state.entries.toMutableMap()
        when (operation) {
            is CoreProvisionOperation.Activate -> {
                available(operation.pin)
                val previous = next[operation.pin.coreId]
                require(previous == null || versionAtLeast(operation.pin.version, previous.active.version)) {
                    "Use an explicitly supported rollback to select an older core version"
                }
                next[operation.pin.coreId] = CoreProvisionEntry(operation.pin, true,
                    if (previous?.active == operation.pin) previous.rollback else previous?.active)
            }
            is CoreProvisionOperation.Disable -> {
                val entry = requireNotNull(next[operation.coreId]) { "Core has no active version pin" }
                next[operation.coreId] = entry.copy(enabled = false)
            }
            is CoreProvisionOperation.Rollback -> {
                val (entry, target) = rollbackSelection(state, operation.coreId)
                // Retain the replaced pin, but never touch save content or assume state-file compatibility.
                next[operation.coreId] = CoreProvisionEntry(target, entry.enabled, entry.active)
            }
            is CoreProvisionOperation.UseBundledDefault -> {
                val default = CoreVersions.default(availableVersions.values.filter { candidate ->
                    candidate.core.id == operation.coreId && runCatching { available(CoreVersionPin.of(candidate.core)) }.isSuccess
                }.map { it.core })
                require(default != null) { "No unambiguous bundled default is available for this core" }
                // An explicit preference reset never migrates or deletes versioned save files.
                next.remove(operation.coreId)
            }
        }
        require(next.size <= 128) { "Too many provisioned cores" }
        return CoreProvisionPlan(operation, state.next(next), state.encode())
    }

    fun commit(current: CoreProvisionState, plan: CoreProvisionPlan): CoreProvisionState {
        require(current.encode() == plan.expectedSnapshot) { "Core selection changed; prepare a fresh provisioning plan" }
        // Revalidate against the current packaged inventory before accepting the update.
        val validated = prepare(current, plan.operation).nextState
        require(validated.encode() == plan.nextState.encode()) { "Packaged rollback selection changed; prepare a fresh provisioning plan" }
        return validated
    }

    /** An explicit rollback also works from an unpinned bundled default; missing saved pins never fall back. */
    fun rollbackTarget(state: CoreProvisionState, coreId: String): CoreVersionPin? =
        runCatching { rollbackSelection(state, coreId).second }.getOrNull()

    private fun rollbackSelection(state: CoreProvisionState, coreId: String): Pair<CoreProvisionEntry, CoreVersionPin> {
        val installed = availableVersions.values.filter { candidate ->
            candidate.core.id == coreId && runCatching { available(CoreVersionPin.of(candidate.core)) }.isSuccess
        }.map { it.core }
        val entry = state.entries[coreId] ?: CoreProvisionEntry(CoreVersionPin.of(
            requireNotNull(CoreVersions.default(installed)) { "No unambiguous bundled default is available" }), true)
        val current = available(entry.active).core
        require(current.rollback.supported) { "This core does not declare compatible rollback" }
        val retained = entry.rollback ?: CoreVersions.default(installed.filter {
            CoreVersions.compare(it.version, current.version) < 0 && versionAtLeast(it.version, current.rollback.minimumVersion!!)
        })?.let(CoreVersionPin::of)
        val target = requireNotNull(retained) { "No compatible previous core version is packaged" }
        require(CoreVersions.compare(target.version, current.version) < 0 && versionAtLeast(target.version, current.rollback.minimumVersion!!)) {
            "Previous version is outside the supported rollback range"
        }
        available(target)
        return entry to target
    }

    fun inspect(state: CoreProvisionState): Map<String, CoreProvisionStatus> = state.entries.mapValues { (_, entry) ->
        val check = runCatching { available(entry.active) }
        CoreProvisionStatus(entry, check.isSuccess, check.exceptionOrNull()?.message)
    }

    /** Inspect alongside this map so an unavailable pin can be shown instead of silently replaced. */
    fun enabledPackages(state: CoreProvisionState): Map<String, PackagedCore> = state.entries.values.filter { it.enabled }.mapNotNull { entry ->
        runCatching { available(entry.active) }.getOrNull()?.let { entry.active.coreId to it.packaged.copy(abis = it.packaged.abis.toSet()) }
    }.toMap()

    private fun available(pin: CoreVersionPin): CoreProvisionCandidate {
        val candidate = requireNotNull(availableVersions[pin]) { "Pinned core version is not packaged" }
        val core = candidate.core
        val packaged = candidate.packaged
        require(core.distribution != CoreDistribution.SOURCE_ONLY && core.minimumHostVersion <= hostVersion && abi in core.abis) { "Pinned core is unsupported on this host" }
        require(packaged.version == pin.version && packaged.commit == pin.commit && packaged.libraryName == core.libraryName && abi in packaged.abis) { "Packaged core identity or ABI does not match its pin" }
        return candidate
    }

    private fun versionAtLeast(actual: String, minimum: String): Boolean {
        return CoreVersions.compare(actual, minimum) >= 0
    }
}

private fun CoreVersionPin.json() = JSONObject().put("coreId", coreId).put("version", version).put("commit", commit)
private fun JSONObject.pin(): CoreVersionPin {
    only("coreId", "version", "commit")
    return CoreVersionPin(text("coreId", 64), text("version", 64), text("commit", 40))
}
