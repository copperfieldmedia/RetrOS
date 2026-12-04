package org.retros.console.emulation.catalog

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CoreProvisioningTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun manifestJson() = ApplicationProvider.getApplicationContext<Context>().assets.open("core-manifest.json").bufferedReader().use { it.readText() }
    private fun descriptor(version: String = "1.0.5", rollbackMinimum: String? = null): CoreDescriptor {
        val root = JSONObject(manifestJson())
        val core = root.getJSONArray("cores").getJSONObject(0)
        root.put("cores", JSONArray().put(core))
        core.put("version", version).put("commit", if (version == "1.0.5") "99bd15ccb151f4282e4239297c65a300815bd78d" else "a".repeat(40))
        core.put("libraryName", "libretros_sameboy_${version.replace(Regex("[^A-Za-z0-9_]"), "_")}.so")
        core.put("rollback", JSONObject().put("supported", rollbackMinimum != null).apply { rollbackMinimum?.let { put("minimumVersion", it) } })
        return CoreManifest.parse(root.toString()).cores.single()
    }
    private fun candidate(core: CoreDescriptor) = CoreProvisionCandidate(core, PackagedCore(core.version, core.commit, core.libraryName, core.abis))
    private fun provisioner(vararg cores: CoreDescriptor) = CoreProvisioner(cores.map(::candidate), 1, "arm64-v8a")
    private fun activate(provisioner: CoreProvisioner, state: CoreProvisionState, core: CoreDescriptor) =
        provisioner.commit(state, provisioner.prepare(state, CoreProvisionOperation.Activate(CoreVersionPin.of(core))))
    private fun apk(vararg entries: Pair<String, ByteArray>): File = temporary.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }

    @Test fun apkInventoryFindsUnextractedAndSplitLibrariesWithoutLoadingThem() {
        val manifest = CoreManifest.parse(manifestJson())
        val core = manifest.cores.single { it.id == "sameboy" && it.version == "1.0.5" }
        val base = apk("assets/core-manifest.json" to manifestJson().toByteArray())
        val arm = apk("lib/arm64-v8a/${core.libraryName}" to byteArrayOf(1, 2, 3))
        val x86 = apk("lib/x86_64/${core.libraryName}" to byteArrayOf(4, 5, 6))
        val result = CorePackageInspector.inspectApks(manifest, listOf(base, arm, x86))
        assertTrue(result.issues.isEmpty())
        assertEquals(setOf("arm64-v8a", "x86_64"), result.installed.getValue("sameboy").abis)
        assertTrue(CorePackageInspector.inspectApks(manifest, listOf(base)).installed.isEmpty())
    }

    @Test fun apkInventoryRequiresExactLibraryPathAndRejectsMalformedEntries() {
        val manifest = CoreManifest.parse(manifestJson())
        val core = manifest.cores.single { it.id == "sameboy" && it.version == "1.0.5" }
        val wrong = apk("assets/${core.libraryName}" to byteArrayOf(1), "lib/mips/${core.libraryName}" to byteArrayOf(1), "lib/arm64-v8a/libother.so" to byteArrayOf(1))
        assertTrue(CorePackageInspector.inspectApks(manifest, listOf(wrong)).installed.isEmpty())
        val emptyLibrary = apk("lib/arm64-v8a/${core.libraryName}" to byteArrayOf())
        assertTrue(CorePackageInspector.inspectApks(manifest, listOf(emptyLibrary)).installed.isEmpty())
        assertEquals(1, CorePackageInspector.inspectApks(manifest, listOf(emptyLibrary)).issues.size)
        val corrupt = temporary.newFile().apply { writeText("not an APK") }
        assertEquals(1, CorePackageInspector.inspectApks(manifest, listOf(corrupt)).issues.size)
    }

    @Test fun activationPinsExactVersionAndDisableKeepsPinAndRollbackMetadata() {
        val old = descriptor("1.0.4")
        val current = descriptor("1.0.5", "1.0.4")
        val provisioner = provisioner(old, current)
        val first = activate(provisioner, CoreProvisionState.empty(), old)
        val second = activate(provisioner, first, current)
        assertEquals(2, second.revision)
        val entry = second.entries.getValue("sameboy")
        assertEquals(CoreVersionPin.of(current), entry.active)
        assertEquals(CoreVersionPin.of(old), entry.rollback)
        assertTrue(entry.enabled)
        val disabled = provisioner.commit(second, provisioner.prepare(second, CoreProvisionOperation.Disable("sameboy")))
        assertEquals(entry.copy(enabled = false), disabled.entries["sameboy"])
        assertTrue(provisioner.enabledPackages(disabled).isEmpty())
        assertTrue(provisioner.inspect(disabled).getValue("sameboy").available)
        assertTrue(second.entries.getValue("sameboy").enabled)
    }

    @Test fun stalePlanAndUnavailableVersionCannotReplaceCurrentSelection() {
        val core = descriptor()
        val provisioner = provisioner(core)
        val empty = CoreProvisionState.empty()
        val plan = provisioner.prepare(empty, CoreProvisionOperation.Activate(CoreVersionPin.of(core)))
        val enabled = provisioner.commit(empty, plan)
        assertThrows(IllegalArgumentException::class.java) { provisioner.commit(enabled, plan) }
        assertThrows(IllegalArgumentException::class.java) {
            provisioner.prepare(enabled, CoreProvisionOperation.Activate(CoreVersionPin.of(descriptor("1.0.4"))))
        }
        val wrongAbi = CoreProvisioner(listOf(candidate(core)), 1, "mips")
        assertThrows(IllegalArgumentException::class.java) { wrongAbi.prepare(empty, CoreProvisionOperation.Activate(CoreVersionPin.of(core))) }
        assertEquals(CoreVersionPin.of(core), enabled.entries.getValue("sameboy").active)
    }

    @Test fun commitRevalidatesCurrentPackagedInventoryAndShowsMissingPins() {
        val core = descriptor()
        val present = provisioner(core)
        val empty = CoreProvisionState.empty()
        val plan = present.prepare(empty, CoreProvisionOperation.Activate(CoreVersionPin.of(core)))
        val gone = provisioner()
        assertThrows(IllegalArgumentException::class.java) { gone.commit(empty, plan) }
        val saved = present.commit(empty, plan)
        val status = gone.inspect(saved).getValue("sameboy")
        assertFalse(status.available)
        assertNotNull(status.issue)
        assertEquals(CoreVersionPin.of(core), status.entry.active)
        assertTrue(gone.enabledPackages(saved).isEmpty())
    }

    @Test fun rollbackNeedsExplicitCompatibilityAndRetainedMatchingPackage() {
        val old = descriptor("1.0.4")
        val current = descriptor("1.0.5", "1.0.4")
        val provisioner = provisioner(old, current)
        val second = activate(provisioner, activate(provisioner, CoreProvisionState.empty(), old), current)
        val back = provisioner.commit(second, provisioner.prepare(second, CoreProvisionOperation.Rollback("sameboy")))
        assertEquals(CoreVersionPin.of(old), back.entries.getValue("sameboy").active)
        assertEquals(CoreVersionPin.of(current), back.entries.getValue("sameboy").rollback)
        val missingOld = provisioner(current)
        assertThrows(IllegalArgumentException::class.java) { missingOld.prepare(second, CoreProvisionOperation.Rollback("sameboy")) }
        val noPromise = descriptor()
        val unsupported = provisioner(old, noPromise)
        val noPromiseState = activate(unsupported, activate(unsupported, CoreProvisionState.empty(), old), noPromise)
        assertThrows(IllegalArgumentException::class.java) { unsupported.prepare(noPromiseState, CoreProvisionOperation.Rollback("sameboy")) }
        val excludesOld = descriptor("1.0.5", "1.0.5")
        assertThrows(IllegalArgumentException::class.java) { provisioner(old, excludesOld).prepare(second, CoreProvisionOperation.Rollback("sameboy")) }
        assertEquals(CoreVersionPin.of(current), second.entries.getValue("sameboy").active)
    }

    @Test fun activationCannotBypassRollbackCompatibilityBySelectingAnOlderVersion() {
        val old = descriptor("1.0.4")
        val current = descriptor()
        val provisioner = provisioner(old, current)
        val state = activate(provisioner, CoreProvisionState.empty(), current)
        assertThrows(IllegalArgumentException::class.java) {
            provisioner.prepare(state, CoreProvisionOperation.Activate(CoreVersionPin.of(old)))
        }
        assertEquals(CoreVersionPin.of(current), state.entries.getValue("sameboy").active)
    }

    @Test fun provisioningSnapshotRoundTripsPinsAndRejectsUnknownOrAmbiguousState() {
        val old = descriptor("1.0.4")
        val current = descriptor("1.0.5", "1.0.4")
        val provisioner = provisioner(old, current)
        val state = activate(provisioner, activate(provisioner, CoreProvisionState.empty(), old), current)
        assertEquals(state.encode(), CoreProvisionState.parse(state.encode()).encode())
        val root = JSONObject(state.encode())
        assertThrows(IllegalArgumentException::class.java) { CoreProvisionState.parse(JSONObject(root.toString()).put("schemaVersion", 2).toString()) }
        assertThrows(IllegalArgumentException::class.java) { CoreProvisionState.parse(JSONObject(root.toString()).put("revision", -1).toString()) }
        val duplicate = JSONObject(root.toString())
        duplicate.getJSONArray("entries").put(duplicate.getJSONArray("entries").getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { CoreProvisionState.parse(duplicate.toString()) }
        assertThrows(IllegalArgumentException::class.java) { CoreProvisionState.parse(state.encode() + "{}") }
        assertThrows(IllegalArgumentException::class.java) { CoreProvisionState.parse("[".repeat(1000) + "]".repeat(1000)) }
    }

    @Test fun realMultiVersionManifestAndApkInventoryHonorRollbackPinsAndMissingVersions() {
        val base = JSONObject(manifestJson()).getJSONArray("cores").getJSONObject(0)
        val old = JSONObject(base.toString()).put("version", "1.0.4").put("commit", "a".repeat(40))
            .put("recommended", false).put("libraryName", "libretros_sameboy_104.so")
        val current = JSONObject(base.toString()).put("rollback", JSONObject().put("supported", true).put("minimumVersion", "1.0.4"))
        val manifest = CoreManifest.parse(JSONObject().put("schemaVersion", 1).put("cores", JSONArray().put(current).put(old)).toString())
        val bundle = apk("lib/arm64-v8a/libretros_sameboy.so" to byteArrayOf(1), "lib/arm64-v8a/libretros_sameboy_104.so" to byteArrayOf(2))
        val scan = CorePackageInspector.inspectApks(manifest, listOf(bundle))
        assertEquals(2, scan.candidates.size)
        assertEquals("1.0.5", scan.installed.getValue("sameboy").version)
        val oldCore = manifest.cores.single { it.version == "1.0.4" }
        val currentCore = manifest.cores.single { it.version == "1.0.5" }
        val provisioner = CoreProvisioner(scan.candidates, 1, "arm64-v8a")
        val upgraded = activate(provisioner, activate(provisioner, CoreProvisionState.empty(), oldCore), currentCore)
        val rolledBack = provisioner.commit(upgraded, provisioner.prepare(upgraded, CoreProvisionOperation.Rollback("sameboy")))
        val pins = rolledBack.entries.mapValues { it.value.active }
        val request = CoreRequest("gb", "gb", "arm64-v8a", gameOverride = "sameboy")
        val selected = CoreCatalog(manifest, 1, scan.installed, pins, scan.candidates).select(request) as CoreSelection.Selected
        assertEquals("1.0.4", selected.core.version)
        val onlyCurrent = CorePackageInspector.inspectApks(manifest, listOf(apk("lib/arm64-v8a/libretros_sameboy.so" to byteArrayOf(1))))
        val unavailable = CoreCatalog(manifest, 1, onlyCurrent.installed, pins, onlyCurrent.candidates)
        assertTrue(unavailable.select(request) is CoreSelection.Rejected)
        assertTrue(unavailable.select(request.copy(gameOverride = null)) is CoreSelection.Rejected)
        assertTrue(CoreCatalog(manifest, 1, scan.installed, pins, scan.candidates, setOf("sameboy")).select(request) is CoreSelection.Rejected)
    }

    @Test fun versionUpdatesUseNumericReleaseAndSemverPrereleaseOrdering() {
        assertTrue(CoreVersions.compare("1.0.5-retros2", "1.0.5-retros1") > 0)
        assertTrue(CoreVersions.compare("1.0.5-retros.10", "1.0.5-retros.2") > 0)
        assertTrue(CoreVersions.compare("1.0.5", "1.0.5-retros2") > 0)
        assertTrue(CoreVersions.compare("1.0.10", "1.0.9") > 0)
        assertEquals(0, CoreVersions.compare("1.0.5+build.1", "1.0.5+build.2"))
        val old = descriptor("1.0.5-retros1")
        val newer = descriptor("1.0.5-retros2", "1.0.5-retros1")
        val provisioner = provisioner(old, newer)
        val updated = activate(provisioner, activate(provisioner, CoreProvisionState.empty(), old), newer)
        assertEquals("1.0.5-retros2", updated.entries.getValue("sameboy").active.version)
    }

    @Test fun bundledSameBoyCanExplicitlyRollBackWithoutAnUpgradeHistory() {
        val manifest = CoreManifest.parse(manifestJson())
        val current = manifest.cores.single { it.id == "sameboy" && it.version == "1.0.5" }
        val old = manifest.cores.single { it.id == "sameboy" && it.version == "1.0.4" }
        assertEquals("98da08c3117a7bf39c7329fc662c0d18cb54707d", old.commit)
        assertEquals("libretros_sameboy_previous.so", old.libraryName)
        assertFalse(old.recommended)
        assertEquals(current.coreOptions.options, old.coreOptions.options)
        val bundle = apk("lib/arm64-v8a/${current.libraryName}" to byteArrayOf(1), "lib/arm64-v8a/${old.libraryName}" to byteArrayOf(2))
        val scan = CorePackageInspector.inspectApks(manifest, listOf(bundle))
        val manager = CoreProvisioner(scan.candidates, 1, "arm64-v8a")
        val empty = CoreProvisionState.empty()
        assertEquals(CoreVersionPin.of(old), manager.rollbackTarget(empty, "sameboy"))
        val plan = manager.prepare(empty, CoreProvisionOperation.Rollback("sameboy"))
        val result = manager.commit(empty, plan)
        assertEquals(CoreVersionPin.of(old), result.entries.getValue("sameboy").active)
        assertEquals(CoreVersionPin.of(current), result.entries.getValue("sameboy").rollback)
        assertTrue(result.entries.getValue("sameboy").enabled)
        assertTrue(empty.entries.isEmpty())
        val selected = CoreCatalog(manifest, 1, scan.installed, result.entries.mapValues { it.value.active }, scan.candidates)
            .select(CoreRequest("gb", "gb", "arm64-v8a", gameOverride = "sameboy")) as CoreSelection.Selected
        assertEquals(old.libraryName, selected.core.libraryName)
        assertEquals(CoreReadiness.EXPERIMENTAL, selected.readiness)
        val pinOnly = activate(manager, empty, current)
        assertEquals(CoreVersionPin.of(old), manager.rollbackTarget(pinOnly, "sameboy"))
        val currentOnly = CoreProvisioner(listOf(candidate(current)), 1, "arm64-v8a")
        assertNull(currentOnly.rollbackTarget(empty, "sameboy"))
        assertThrows(IllegalArgumentException::class.java) { currentOnly.commit(empty, plan) }
    }

    @Test fun rollbackPlanCannotSilentlySelectADifferentVersionAfterInventoryChanges() {
        val current = descriptor("1.0.6", "1.0.4")
        val old = descriptor("1.0.4")
        val initial = provisioner(current, old)
        val state = activate(initial, CoreProvisionState.empty(), current)
        val plan = initial.prepare(state, CoreProvisionOperation.Rollback("sameboy"))
        val changed = provisioner(current, old, descriptor("1.0.5"))
        assertEquals("1.0.5", changed.rollbackTarget(state, "sameboy")?.version)
        assertThrows(IllegalArgumentException::class.java) { changed.commit(state, plan) }
        assertEquals("1.0.6", state.entries.getValue("sameboy").active.version)
    }

    @Test fun explicitBundledDefaultResetRepairsUnavailablePinAndKeepsPriorSnapshot() {
        val future = descriptor("1.0.6")
        val futureManager = provisioner(future)
        val pinned = activate(futureManager, CoreProvisionState.empty(), future)
        val current = provisioner(descriptor())
        assertFalse(current.inspect(pinned).getValue("sameboy").available)
        val reset = current.commit(pinned, current.prepare(pinned, CoreProvisionOperation.UseBundledDefault("sameboy")))
        assertTrue(reset.entries.isEmpty())
        assertEquals("1.0.6", pinned.entries.getValue("sameboy").active.version)
        assertThrows(IllegalArgumentException::class.java) { provisioner().prepare(pinned, CoreProvisionOperation.UseBundledDefault("sameboy")) }
    }
}
