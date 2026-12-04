package org.retros.console.emulation.catalog

import android.content.Context
import java.io.File
import java.util.zip.ZipFile

data class CorePackageScan(val installed: Map<String, PackagedCore>, val issues: List<String>, val candidates: List<CoreProvisionCandidate>)

/** Looks inside installed APKs, including unextracted native libraries and ABI splits. No core is loaded. */
object CorePackageInspector {
    fun inspect(context: Context, bundledManifest: CoreManifest): CorePackageScan {
        val app = context.applicationInfo
        return inspectApks(bundledManifest, (listOfNotNull(app.sourceDir) + app.splitSourceDirs.orEmpty()).map(::File))
    }

    /** The manifest must come from this installed build, not an unrelated remote catalogue. */
    fun inspectApks(bundledManifest: CoreManifest, apkFiles: List<File>): CorePackageScan {
        require(apkFiles.size in 1..128) { "Invalid APK inventory" }
        val expected = bundledManifest.cores.flatMap { core -> core.abis.map { abi -> "lib/$abi/${core.libraryName}" to (CoreVersionPin.of(core) to abi) } }.toMap()
        val found = mutableMapOf<CoreVersionPin, MutableSet<String>>()
        val issues = mutableListOf<String>()
        for ((index, apk) in apkFiles.withIndex()) {
            try {
                val present = mutableListOf<Pair<CoreVersionPin, String>>()
                ZipFile(apk).use { zip ->
                    require(zip.size() <= 200_000) { "APK entry limit exceeded" }
                    val entries = zip.entries()
                    val seen = mutableSetOf<String>()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val target = expected[entry.name] ?: continue
                        require(seen.add(entry.name)) { "Duplicate core library in APK" }
                        require(!entry.isDirectory && entry.size in 1..134_217_728) { "Invalid core library entry" }
                        present += target
                    }
                }
                present.forEach { (coreId, abi) -> found.getOrPut(coreId) { mutableSetOf() }.add(abi) }
            } catch (_: Exception) {
                issues += "Could not verify native core entries in APK ${index + 1}."
            }
        }
        val candidates = bundledManifest.cores.mapNotNull { core ->
            found[CoreVersionPin.of(core)]?.takeIf { it.isNotEmpty() }?.let { abis -> CoreProvisionCandidate(core, PackagedCore(core.version, core.commit, core.libraryName, abis.toSet())) }
        }
        val installed = candidates.groupBy { it.core.id }.mapNotNull { (id, builds) ->
            CoreVersions.default(builds.map { it.core })?.let { selected -> id to builds.single { it.core === selected }.packaged }
        }.toMap()
        return CorePackageScan(installed, issues.toList(), candidates)
    }
}
