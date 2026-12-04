package org.retros.console.emulation.catalog

/** Host-supplied evidence about the actual packaged binary, never inferred from a manifest declaration. */
data class PackagedCore(val version: String, val commit: String, val libraryName: String, val abis: Set<String>)
data class CoreRequest(
    val systemId: String, val extension: String, val abi: String, val backend: String? = null,
    val gameOverride: String? = null, val deviceId: String? = null,val androidApi: Int = Int.MAX_VALUE
)
enum class CoreAvailability { INSTALLED, NOT_INSTALLED, PACKAGE_MISMATCH }
enum class CoreReadiness { UNAVAILABLE, EXPERIMENTAL, TESTED, KNOWN_FAILURE }
enum class CoreSelectionReason { GAME_OVERRIDE, TESTED_DEVICE, RECOMMENDED_INSTALLED, AVAILABLE_SUPPORTED }
sealed interface CoreSelection {
    data class Selected(
        val core: CoreDescriptor, val availability: CoreAvailability, val compatibility: CompatibilityStatus,
        val reason: CoreSelectionReason
    ) : CoreSelection {
        val readyToLaunch: Boolean get() = availability == CoreAvailability.INSTALLED
        val readiness: CoreReadiness get() = when {
            !readyToLaunch -> CoreReadiness.UNAVAILABLE
            compatibility == CompatibilityStatus.PASSED -> CoreReadiness.TESTED
            compatibility == CompatibilityStatus.FAILED -> CoreReadiness.KNOWN_FAILURE
            else -> CoreReadiness.EXPERIMENTAL
        }
    }
    data class Rejected(val message: String, val explicitOverride: Boolean = false) : CoreSelection
}

class CoreCatalog(
    val manifest: CoreManifest, val hostVersion: Int, installed: Map<String, PackagedCore>,
    pins: Map<String, CoreVersionPin> = emptyMap(), packagedVersions: List<CoreProvisionCandidate> = emptyList(),
    disabled: Set<String> = emptySet()
) {
    private val installed = installed.mapValues { it.value.copy(abis = it.value.abis.toSet()) }
    private val pins = pins.toMap()
    private val disabled = disabled.toSet()
    private val packagedVersions = packagedVersions.map { it.copy(packaged = it.packaged.copy(abis = it.packaged.abis.toSet())) }
    init { require(hostVersion in 1..1_000_000); require(pins.all { (id, pin) -> id == pin.coreId }) }

    fun availability(core: CoreDescriptor, abi: String): CoreAvailability {
        val packages = packagedVersions.filter { it.core.id == core.id }.map { it.packaged } + listOfNotNull(installed[core.id])
        if (packages.isEmpty()) return CoreAvailability.NOT_INSTALLED
        return if (packages.any { it.version == core.version && it.commit == core.commit && it.libraryName == core.libraryName && abi in it.abis })
            CoreAvailability.INSTALLED else CoreAvailability.PACKAGE_MISMATCH
    }

    fun compatibility(core: CoreDescriptor, request: CoreRequest): CompatibilityStatus {
        // A multi-format core needs an observed/explicit format before borrowing test evidence.
        val backend = request.backend ?: core.renderBackends.singleOrNull() ?: return CompatibilityStatus.UNTESTED
        return core.testedDevices.firstOrNull {
            it.deviceId == request.deviceId && it.abi == request.abi && it.systemId == request.systemId && it.backend == backend && it.hostVersion == hostVersion
        }?.status ?: CompatibilityStatus.UNTESTED
    }

    fun select(request: CoreRequest): CoreSelection {
        val override = request.gameOverride
        if (override != null) {
            val builds = manifest.cores.filter { it.id == override }
            if (builds.isEmpty()) return CoreSelection.Rejected("The selected game core is not in this catalogue.", true)
            val pinned = pins[override]
            val core = if (pinned != null) builds.singleOrNull { CoreVersionPin.of(it) == pinned }
                else preferredBuild(builds.filter { unsupported(it, request) == null }, request)
            if (core == null) return CoreSelection.Rejected("The selected core version is unavailable or ambiguous; choose an installed version.", true)
            unsupported(core, request)?.let { return CoreSelection.Rejected("The selected game core cannot run this request: $it", true) }
            val selected = selected(core, request, CoreSelectionReason.GAME_OVERRIDE)
            return if (selected.readyToLaunch) selected else CoreSelection.Rejected("The selected game core's matching binary is not installed for this ABI.", true)
        }
        val candidates = mutableListOf<CoreDescriptor>()
        for ((id, builds) in manifest.cores.groupBy { it.id }.toSortedMap()) {
            val supported = builds.filter { unsupported(it, request) == null }
            if (supported.isEmpty()) continue
            val pin = pins[id]
            val core = if (pin != null) {
                val pinned = supported.singleOrNull { CoreVersionPin.of(it) == pin }
                if (pinned == null || availability(pinned, request.abi) != CoreAvailability.INSTALLED)
                    return CoreSelection.Rejected("The pinned $id version is unavailable for this request; choose an installed version.")
                pinned
            } else preferredBuild(supported.filter { compatibility(it, request) != CompatibilityStatus.FAILED }, request)
            if (core != null && compatibility(core, request) != CompatibilityStatus.FAILED) candidates += core
        }
        val installedCandidates = candidates.filter { availability(it, request.abi) == CoreAvailability.INSTALLED }
        installedCandidates.firstOrNull { compatibility(it, request) == CompatibilityStatus.PASSED }
            ?.let { return selected(it, request, CoreSelectionReason.TESTED_DEVICE) }
        installedCandidates.firstOrNull { it.recommended }
            ?.let { return selected(it, request, CoreSelectionReason.RECOMMENDED_INSTALLED) }
        (installedCandidates.firstOrNull() ?: candidates.firstOrNull())
            ?.let { return selected(it, request, CoreSelectionReason.AVAILABLE_SUPPORTED) }
        return CoreSelection.Rejected("No supported core is available for this content and host.")
    }

    private fun preferredBuild(builds: List<CoreDescriptor>, request: CoreRequest): CoreDescriptor? {
        val installed = builds.filter { availability(it, request.abi) == CoreAvailability.INSTALLED }
        val tested = installed.filter { compatibility(it, request) == CompatibilityStatus.PASSED }
        return CoreVersions.default(tested.ifEmpty { installed.ifEmpty { builds } })
    }

    private fun selected(core: CoreDescriptor, request: CoreRequest, reason: CoreSelectionReason) =
        CoreSelection.Selected(core, availability(core, request.abi), compatibility(core, request), reason)

    private fun unsupported(core: CoreDescriptor, request: CoreRequest): String? = when {
        core.id in disabled -> "core disabled"
        core.distribution == CoreDistribution.SOURCE_ONLY -> "source-only distribution"
        hostVersion < core.minimumHostVersion -> "host update required"
        request.androidApi < core.minimumAndroidApi -> "Android API ${core.minimumAndroidApi} or newer is required"
        request.systemId !in core.systems -> "unsupported console"
        request.extension.lowercase(java.util.Locale.ROOT).removePrefix(".") !in core.contentExtensions -> "unsupported content type"
        request.abi !in core.abis -> "unsupported ABI"
        request.backend != null && request.backend !in core.renderBackends -> "unsupported video backend"
        else -> null
    }
}
