package org.retros.console.emulation.catalog

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CoreCatalogTest {
    @Test fun armsxBiosSelectionAndRestartSettingsFollowTheCore() {
        val core=CoreManifest.parse(bundledJson()).cores.single {it.id=="armsx2"}
        fun bios(choice: String, installed: Set<String>) =
            org.retros.console.emulation.runtime.NativeFirmwarePolicy.required(core,mapOf("armsx2_bios" to choice),"iso",installed::contains).single().filename
        assertEquals("ps2-bios.bin",bios("auto",emptySet()))
        assertEquals("ps2-bios-alt2.bin",bios("auto",setOf("ps2-bios-alt2.bin")))
        assertEquals("ps2-bios-alt1.bin",bios("ps2-bios-alt1.bin",setOf("ps2-bios.bin")))
        val options=core.coreOptions.byKey
        assertEquals(24,options.size)
        assertEquals(setOf("Video","Filtering","Patches","Performance","System","Input"),options.values.map {it.group}.toSet())
        assertEquals(setOf("Vulkan","OpenGL","Software"),options.getValue("armsx2_renderer").choices)
        assertTrue(options.getValue("armsx2_renderer").restartRequired)
        assertTrue(options.getValue("armsx2_fast_boot").restartRequired)
        assertFalse(options.getValue("armsx2_upscale").restartRequired)
    }
    @Test fun onlySupportedArchiveFormatsAreOfferedForNativeLaunch() {
        val cores=CoreManifest.parse(bundledJson()).cores.associateBy {it.id}
        fun extension(id: String)=org.retros.console.emulation.runtime.NativeRuntime.requestExtension(cores.getValue(id),"zip")
        assertEquals("zip",extension("geolith"));assertEquals("zip",extension("play"));assertEquals("zip",extension("dolphin"))
        assertEquals("zip",extension("ppsspp"));assertEquals("zip",extension("flycast"))
        assertEquals("nds",extension("melonds-ds"));assertTrue(extension("stella2023") in setOf("a26","bin"))
        assertTrue(extension("sameboy") in setOf("gb","gbc"))
        assertTrue(extension("swanstation") in cores.getValue("swanstation").contentExtensions)
        assertTrue(org.retros.console.emulation.runtime.NativeRuntime.requestExtension(cores.getValue("swanstation"),"7z") in cores.getValue("swanstation").contentExtensions)
        assertEquals("7z",org.retros.console.emulation.runtime.NativeRuntime.requestExtension(cores.getValue("play"),"7z"))
    }
    @Test fun expandedSettingsHonourUpstreamRestartAndBackendRestrictions() {
        val manifest=CoreManifest.parse(bundledJson())
        for(core in manifest.cores.filter {it.id in setOf("ppsspp","flycast","melonds-ds")}) {
            for(option in core.coreOptions.byKey.values) {
                val description=(option.label+" "+option.description).lowercase()
                if("restart" in description && option.key !in setOf("ppsspp_cropto16x9","ppsspp_internal_resolution"))
                    assertTrue("${option.key} contradicts its upstream restart requirement",option.restartRequired)
                if(core.id=="ppsspp" && "vulkan only" in description && "gl/vulkan only" !in description)
                    assertTrue("${option.key} requires an unavailable backend",option.unavailableReason.isNotBlank())
            }
        }
    }
    @Test fun dsFirmwarePickerMatchesInstalledImageAndKeepsBuiltinBootAsDefault() {
        val ds=CoreManifest.parse(bundledJson()).cores.single { it.id=="melonds-ds" }
        val options=ds.coreOptions.byKey
        val mode=options.getValue("melonds_sysfile_mode")
        val image=options.getValue("melonds_firmware_nds_path")
        assertEquals("builtin",mode.defaultValue)
        assertTrue(mode.unavailableReason.isBlank() && image.unavailableReason.isBlank())
        assertEquals(ds.firmware.single { it.id=="ds-firmware" }.filename,image.defaultValue)
        assertTrue(image.defaultValue in image.choices && image.restartRequired)
    }
    @Test fun dolphinDoesNotAdvertiseDesktopBackendLatencyAsAnAndroidControl() {
        val core=CoreManifest.parse(bundledJson()).cores.single {it.id=="dolphin"}
        val latency=core.coreOptions.byKey.getValue("Main.Core.AudioLatency")
        assertTrue(latency.unavailableReason.contains("Cubeb"))
        assertTrue(latency.unavailableReason.contains("OpenAL"))
    }
    @Test fun n64OffersOnlyConnectedPlayerOneAccessories() {
        val core=CoreManifest.parse(bundledJson()).cores.single {it.id=="mupen64plus-next"}
        val pak=core.coreOptions.byKey.getValue("mupen64plus-pak1")
        assertEquals(setOf("none","memory"),pak.choices)
        assertEquals("memory",pak.defaultValue)
        assertFalse(pak.accepts("rumble") || pak.accepts("transfer"))
    }
    @Test fun bundledCoreSystemsUseTheFrontendCanonicalIdentifiers() {
        val known=org.retros.console.model.Systems.all.map {it.id}.toSet()
        CoreManifest.parse(bundledJson()).cores.forEach {core->
            assertTrue("Unknown frontend system in ${core.id}: ${core.systems-known}",known.containsAll(core.systems))
        }
    }
    private fun bundledJson() = ApplicationProvider.getApplicationContext<Context>().assets.open("core-manifest.json").bufferedReader().use { it.readText() }
    private fun core(id: String = "sameboy", recommended: Boolean = true) = JSONObject(bundledJson()).getJSONArray("cores").getJSONObject(0)
        .put("id", id).put("recommended", recommended).put("libraryName", "libretros_${id}.so")
    private fun manifest(vararg cores: JSONObject) = CoreManifest.parse(JSONObject().put("schemaVersion", 1).put("cores", JSONArray(cores.toList())).toString())
    private fun packaged(core: CoreDescriptor) = PackagedCore(core.version, core.commit, core.libraryName, core.abis)
    private fun catalog(manifest: CoreManifest, installedIds: Set<String> = manifest.cores.map { it.id }.toSet(), host: Int = 1): CoreCatalog {
        val candidates = manifest.cores.filter { it.id in installedIds }.map { CoreProvisionCandidate(it, packaged(it)) }
        val installed = candidates.groupBy { it.core.id }.mapValues { (_, versions) -> packaged(requireNotNull(CoreVersions.default(versions.map { it.core }))) }
        return CoreCatalog(manifest, host, installed, packagedVersions = candidates)
    }
    private fun request() = CoreRequest("gb", "gb", "arm64-v8a", deviceId = "test-phone-api35")
    private fun tested(core: JSONObject, status: String = "passed", system: String = "gb", host: Int = 1) = core.put("testedDevices", JSONArray().put(JSONObject()
        .put("deviceId", "test-phone-api35").put("abi", "arm64-v8a").put("systemId", system).put("backend", "software-xrgb8888")
        .put("hostVersion", host).put("status", status).put("testedAt", "2026-11-20").put("evidence", "test-fixtures/device-result.json")))

    @Test fun bundledManifestPinsSourceAndKeepsPackagingSeparateFromDeviceEvidence() {
        val manifest = CoreManifest.parse(bundledJson())
        val sameboy = manifest.cores.single { it.id == "sameboy" && it.version == "1.0.5" }
        assertEquals("sameboy", sameboy.id)
        assertEquals("1.0.5", sameboy.version)
        assertEquals("99bd15ccb151f4282e4239297c65a300815bd78d", sameboy.commit)
        assertEquals("libretros_sameboy.so", sameboy.libraryName)
        assertEquals(setOf("arm64-v8a", "x86_64"), sameboy.abis)
        assertEquals("MIT AND CC0-1.0", sameboy.spdx)
        assertTrue(sameboy.firmware.isEmpty())
        val uninstalled = CoreCatalog(manifest, 1, emptyMap()).select(request()) as CoreSelection.Selected
        assertEquals(CoreAvailability.NOT_INSTALLED, uninstalled.availability)
        assertEquals(CompatibilityStatus.UNTESTED, uninstalled.compatibility)
        assertFalse(uninstalled.readyToLaunch)
        assertEquals(CoreReadiness.UNAVAILABLE, uninstalled.readiness)
        val installed = catalog(manifest).select(request()) as CoreSelection.Selected
        assertTrue(installed.readyToLaunch)
        assertEquals(CompatibilityStatus.UNTESTED, installed.compatibility)
        assertEquals(CoreReadiness.EXPERIMENTAL, installed.readiness)
    }

    @Test fun gbaUsesTheVerifiedRgb565CoreWithoutInventingRtcOrDeviceResults() {
        val manifest = CoreManifest.parse(bundledJson())
        val core = manifest.cores.single { it.id == "mgba" }
        assertEquals("26b7884bc25a5933960f3cdcd98bac1ae14d42e2", core.commit)
        assertEquals(setOf("gba"), core.systems)
        assertEquals(setOf("gba"), core.contentExtensions)
        assertEquals(setOf("software-rgb565"), core.softwareBackends)
        assertFalse("rtc" in core.capabilities)
        assertFalse(core.firmware.single().required)
        val frameskip = core.coreOptions.byKey.getValue("mgba_frameskip")
        assertEquals("0", frameskip.defaultValue)
        assertEquals(CoreOptionType.INTEGER, frameskip.type)
        assertEquals(0.0, frameskip.minimum)
        assertEquals(10.0, frameskip.maximum)
        assertTrue((0..10).all { frameskip.accepts(it.toString()) })
        assertFalse(frameskip.accepts("disabled") || frameskip.accepts("auto") || frameskip.accepts("11"))
        val request = request().copy(systemId = "gba", extension = "gba")
        val selected = catalog(manifest).select(request) as CoreSelection.Selected
        assertEquals("mgba", selected.core.id)
        assertEquals(CoreReadiness.EXPERIMENTAL, selected.readiness)
        assertTrue(catalog(manifest).select(request.copy(backend = "software-xrgb8888")) is CoreSelection.Rejected)
    }

    @Test fun multiFormatCoreNeedsAnExactBackendBeforeClaimingTestedCompatibility() {
        val manifest = manifest(tested(core()).put("softwareBackends", JSONArray(listOf("software-xrgb8888", "software-rgb565"))))
        val catalog = catalog(manifest)
        assertEquals(CompatibilityStatus.UNTESTED, (catalog.select(request()) as CoreSelection.Selected).compatibility)
        assertEquals(CompatibilityStatus.PASSED, (catalog.select(request().copy(backend = "software-xrgb8888")) as CoreSelection.Selected).compatibility)
        assertEquals(CompatibilityStatus.UNTESTED, (catalog.select(request().copy(backend = "software-rgb565")) as CoreSelection.Selected).compatibility)
    }

    @Test fun megaDriveUsesThePinnedRawCartridgeProfileAndNeverClaimsDeviceValidation() {
        val manifest = CoreManifest.parse(bundledJson())
        val core = manifest.cores.single { it.id == "blastem" }
        assertEquals("ec73825ece2a134beb7825a5fd6fd21a398ff12e", core.commit)
        assertEquals("libretros_blastem.so", core.libraryName)
        assertEquals(setOf("megadrive"), core.systems)
        assertEquals(setOf("md", "gen", "bin", "smd"), core.contentExtensions)
        assertEquals(setOf("software-xrgb8888"), core.softwareBackends)
        assertFalse("rtc" in core.capabilities)
        assertTrue(core.firmware.isEmpty())
        assertTrue(core.testedDevices.isEmpty())
        assertEquals("U", core.coreOptions.byKey.getValue("blastem_region").defaultValue)
        assertEquals("gamepad6.1", core.coreOptions.byKey.getValue("blastem_io_1").defaultValue)
        assertTrue(core.coreOptions.byKey.getValue("blastem_io_2").unavailableReason.isNotBlank())
        assertEquals("none",core.coreOptions.byKey.getValue("blastem_io_2").defaultValue)
        assertTrue(core.coreOptions.byKey.getValue("blastem_model").unavailableReason.isNotBlank())
        assertEquals(CoreReadiness.EXPERIMENTAL, (catalog(manifest).select(CoreRequest("megadrive", "bin", "arm64-v8a")) as CoreSelection.Selected).readiness)
        assertEquals(CoreReadiness.EXPERIMENTAL, (catalog(manifest).select(CoreRequest("megadrive", "smd", "arm64-v8a")) as CoreSelection.Selected).readiness)
        assertTrue(catalog(manifest).select(CoreRequest("segacd", "bin", "arm64-v8a")) is CoreSelection.Rejected)
    }

    @Test fun nesAndSnesDescriptorsKeepAuditedFirmwareAndCartridgeLimitsVisible() {
        val manifest = CoreManifest.parse(bundledJson())
        val nes = manifest.cores.single { it.id == "mesen" }
        val snes = manifest.cores.single { it.id == "bsnes" }
        assertEquals("0102910c39ad1a62bc3f784466f3f67ca9eae335", nes.commit)
        assertEquals("0.9.9-retros1", nes.version)
        assertTrue(nes.contentScope.contains("Unexposed persistent stores"))
        assertEquals(setOf("nes", "unf", "unif"), nes.contentExtensions)
        assertTrue(nes.firmware.isEmpty())
        assertFalse("fds" in nes.contentExtensions)
        assertEquals("115-retros1", snes.version)
        assertEquals(setOf("software-0rgb1555"), snes.softwareBackends)
        assertTrue(snes.contentScope.contains("Coprocessors"))
        assertFalse("rtc" in snes.capabilities)
        val ipl = snes.firmware.single()
        assertTrue(ipl.required)
        assertEquals("ipl.rom", ipl.filename)
        assertEquals(64, ipl.sizeBytes)
        assertEquals("c95f88b299030d5afa55b1031e2b5ef2dff650c4b4e6bb6f8b1359436521278f", ipl.sha256)
        assertTrue(nes.testedDevices.isEmpty() && snes.testedDevices.isEmpty())
    }

    @Test fun manifestRejectsUnknownSchemasTypesTrailingInputAndOversizeDocuments() {
        val root = JSONObject(bundledJson())
        assertThrows(IllegalArgumentException::class.java) { CoreManifest.parse(root.put("schemaVersion", 2).toString()) }
        assertThrows(IllegalArgumentException::class.java) { CoreManifest.parse(root.put("schemaVersion", "1").toString()) }
        assertThrows(IllegalArgumentException::class.java) { CoreManifest.parse(bundledJson() + " {}") }
        assertThrows(IllegalArgumentException::class.java) { CoreManifest.parse(" ".repeat(CoreManifest.MAX_JSON_BYTES + 1)) }
        assertThrows(IllegalArgumentException::class.java) { CoreManifest.parse("[".repeat(1000) + "]".repeat(1000)) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("coreOptions", JSONObject().put("schemaVersion", 2).put("options", JSONArray()))) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("undocumented", true)) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("recommended", "true")) }
    }

    @Test fun manifestRejectsAmbiguousIdsAndUnsafeSourceBinaryAndContentFields() {
        assertThrows(IllegalArgumentException::class.java) { manifest(core(), core()) }
        for ((field, invalid) in listOf("id" to "../sameboy", "version" to "release latest", "commit" to "main", "libraryName" to "../lib.so", "spdx" to "UnreviewedLicense"))
            assertThrows(field, IllegalArgumentException::class.java) { manifest(core().put(field, invalid)) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("upstream", JSONObject().put("name", "SameBoy").put("url", "http://example.org/source"))) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("abis", JSONArray(listOf("arm64-v8a", "arm64-v8a")))) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("contentExtensions", JSONArray(listOf("../gb")))) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("capabilities", JSONArray(listOf("unverified-feature")))) }
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("rollback", JSONObject().put("supported", true))) }
        val firmware = JSONObject().put("id", "boot").put("filename", "../boot.bin").put("required", true)
        assertThrows(IllegalArgumentException::class.java) { manifest(core().put("firmware", JSONArray().put(firmware))) }
    }

    @Test fun testEvidenceRequiresAnObservedResultAndValidScope() {
        for (status in listOf("untested", "supported", "unknown"))
            assertThrows(IllegalArgumentException::class.java) { manifest(tested(core(), status)) }
        assertThrows(IllegalArgumentException::class.java) { manifest(tested(core(), system = "ps2")) }
        val invalidDate = tested(core())
        invalidDate.getJSONArray("testedDevices").getJSONObject(0).put("testedAt", "2026-02-30")
        assertThrows(IllegalArgumentException::class.java) { manifest(invalidDate) }
        val duplicate = tested(core())
        duplicate.getJSONArray("testedDevices").put(duplicate.getJSONArray("testedDevices").getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { manifest(duplicate) }
    }

    @Test fun packageVersionCommitLibraryAndAbiMustMatchBeforeLaunch() {
        val manifest = manifest(core())
        val descriptor = manifest.cores.single()
        val correct = packaged(descriptor)
        for (binary in listOf(correct.copy(version = "1.0.4"), correct.copy(commit = "0".repeat(40)), correct.copy(libraryName = "libother.so"), correct.copy(abis = setOf("x86_64")))) {
            val catalog = CoreCatalog(manifest, 1, mapOf(descriptor.id to binary))
            assertEquals(CoreAvailability.PACKAGE_MISMATCH, catalog.availability(descriptor, "arm64-v8a"))
            assertTrue(catalog.select(request().copy(gameOverride = "sameboy")) is CoreSelection.Rejected)
        }
    }

    @Test fun explicitOverrideWinsButNeverSilentlyFallsBackWhenItCannotLaunch() {
        val manifest = manifest(core("recommended"), tested(core("tested", false)), core("chosen", false))
        val catalog = catalog(manifest)
        val selected = catalog.select(request().copy(gameOverride = "chosen")) as CoreSelection.Selected
        assertEquals("chosen", selected.core.id)
        assertEquals(CoreSelectionReason.GAME_OVERRIDE, selected.reason)
        for (invalid in listOf("", "missing")) {
            val rejected = catalog.select(request().copy(gameOverride = invalid)) as CoreSelection.Rejected
            assertTrue(rejected.explicitOverride)
        }
        val unavailable = catalog(manifest, setOf("recommended", "tested")).select(request().copy(gameOverride = "chosen")) as CoreSelection.Rejected
        assertTrue(unavailable.explicitOverride)
        assertTrue(catalog.select(request().copy(gameOverride = "chosen", systemId = "ps2")) is CoreSelection.Rejected)
    }

    @Test fun exactTestedCompatibilityOutranksRecommendedInstalledAndIsNotInferredAcrossDevices() {
        val manifest = manifest(core("recommended"), tested(core("tested", false)))
        val catalog = catalog(manifest)
        val selected = catalog.select(request()) as CoreSelection.Selected
        assertEquals("tested", selected.core.id)
        assertEquals(CoreSelectionReason.TESTED_DEVICE, selected.reason)
        assertEquals(CompatibilityStatus.PASSED, selected.compatibility)
        assertEquals(CoreReadiness.TESTED, selected.readiness)
        for (different in listOf(request().copy(deviceId = "another-phone"), request().copy(systemId = "gbc", extension = "gbc"), request().copy(abi = "x86_64"))) {
            val other = catalog.select(different) as CoreSelection.Selected
            assertEquals("recommended", other.core.id)
            assertEquals(CompatibilityStatus.UNTESTED, other.compatibility)
        }
        assertEquals("recommended", (catalog(manifest, host = 2).select(request()) as CoreSelection.Selected).core.id)
    }

    @Test fun deterministicRecommendationPrefersInstalledAndAvoidsKnownFailedTests() {
        val first = manifest(tested(core("failed"), "failed"), core("zeta"), core("alpha"), tested(core("download", false)))
        val second = manifest(*first.cores.map { descriptor ->
            if (descriptor.id == "failed") tested(core(descriptor.id), "failed") else if (descriptor.id == "download") tested(core(descriptor.id, false)) else core(descriptor.id)
        }.reversed().toTypedArray())
        for (manifest in listOf(first, second)) {
            val selected = catalog(manifest, setOf("failed", "zeta", "alpha")).select(request()) as CoreSelection.Selected
            assertEquals("alpha", selected.core.id)
            assertEquals(CoreSelectionReason.RECOMMENDED_INSTALLED, selected.reason)
        }
        val failedOnly = catalog(manifest(tested(core(), "failed")))
        assertTrue(failedOnly.select(request()) is CoreSelection.Rejected)
        // A deliberate override remains visible as FAILED evidence, never relabelled as verified.
        val forced = failedOnly.select(request().copy(gameOverride = "sameboy")) as CoreSelection.Selected
        assertEquals(CompatibilityStatus.FAILED, forced.compatibility)
    }

    @Test fun supportedFallbackAndUnsupportedHostRequestsRemainExplicit() {
        val manifest = manifest(core("zeta", false), core("alpha", false))
        val selected = catalog(manifest).select(request()) as CoreSelection.Selected
        assertEquals("alpha", selected.core.id)
        assertEquals(CoreSelectionReason.AVAILABLE_SUPPORTED, selected.reason)
        for (request in listOf(request().copy(systemId = "nes"), request().copy(extension = "zip"), request().copy(abi = "mips"), request().copy(backend = "vulkan")))
            assertTrue(catalog(manifest).select(request) is CoreSelection.Rejected)
        assertTrue(catalog(manifest(core().put("minimumHostVersion", 2))).select(request()) is CoreSelection.Rejected)
        assertTrue(catalog(manifest(core().put("distribution", "source-only"))).select(request()) is CoreSelection.Rejected)
    }
}
