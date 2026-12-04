package org.retros.console.emulation.runtime

import android.app.Application
import android.util.AtomicFile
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NativeDiagnosticsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val directory get() = File(temporary.root, "diagnostics")
    private val storeFile get() = File(directory, "sessions.json")
    private fun store() = NativeDiagnostics(directory)
    private fun report(index: Int = 1) = NativeDiagnosticReport(
        hostVersion = 1, coreId = "sameboy", coreVersion = "1.0.5", abi = "arm64-v8a", deviceModel = "CPH2025",
        durationMs = index * 1000L, frames = index * 60L, fpsMin = 59.0, fpsMax = 61.0, fpsAverage = 60.0,
        audioUnderruns = index.toLong(), status = NativeDiagnosticStatus.COMPLETED
    )
    private fun files() = directory.walkTopDown().filter { it.isFile }.associate { it.name to digest(it.readBytes()) }
    private val aggregateFields = setOf("hostVersion", "coreId", "coreVersion", "abi", "deviceModel", "durationMs", "frames",
        "fpsMin", "fpsMax", "fpsAverage", "audioUnderruns", "status")

    @Test fun collectionIsDefaultOffAndDisabledRecordingCreatesNoFilesEvenForInvalidInput() {
        assertFalse(NativeDiagnostics.enabled(emptyMap()))
        for (value in listOf("false", "TRUE", "1", " true ", "")) {
            assertFalse(NativeDiagnostics.enabled(mapOf(NativeDiagnostics.SETTING_KEY to value)))
        }
        assertTrue(NativeDiagnostics.enabled(mapOf(NativeDiagnostics.SETTING_KEY to "true")))
        val store = store()
        assertFalse(store.record(false, report().copy(coreId = "../private-library", fpsAverage = Double.NaN)))
        assertTrue(store.read().isEmpty())
        assertEquals(0, JSONObject(store.export().toString(Charsets.UTF_8)).getJSONArray("reports").length())
        assertFalse(directory.exists())
    }

    @Test fun orderedAtomicRetentionKeepsOnlyTheLastTwentyReportsWithoutTimestamps() {
        val store = store()
        for (index in 1..27) assertTrue(store.record(true, report(index)))
        val reports = store.read()
        assertEquals((8..27).map { it * 60L }, reports.map { it.frames })
        assertEquals(NativeDiagnostics.MAX_REPORTS, reports.size)
        assertTrue(storeFile.length() <= NativeDiagnostics.MAX_STORE_BYTES)
        val json = JSONObject(store.export().toString(Charsets.UTF_8))
        assertEquals(setOf("schema", "reports"), json.keys().asSequence().toSet())
        for (index in 0 until json.getJSONArray("reports").length()) {
            val row = json.getJSONArray("reports").getJSONObject(index)
            assertEquals(aggregateFields, row.keys().asSequence().toSet())
            assertTrue(row.toString().toByteArray(Charsets.UTF_8).size <= NativeDiagnostics.MAX_REPORT_BYTES)
        }
    }

    @Test fun invalidMetadataCountersAndFrameRatesCannotChangeExistingReports() {
        val store = store()
        store.record(true, report())
        val before = files()
        val invalid = listOf(
            report().copy(hostVersion = 0), report().copy(coreId = "../game"), report().copy(coreVersion = "file:///private/Game.gb"),
            report().copy(coreVersion = "1".repeat(65)), report().copy(abi = "unknown"), report().copy(deviceModel = "phone\nsecret"),
            report().copy(deviceModel = "content://private/game"), report().copy(deviceModel = "A".repeat(97)),
            report().copy(durationMs = -1), report().copy(durationMs = 7L * 24 * 60 * 60 * 1000 + 1),
            report().copy(frames = -1), report().copy(frames = 1_000_000_001), report().copy(audioUnderruns = -1),
            report().copy(fpsMin = Double.NaN), report().copy(fpsMax = Double.POSITIVE_INFINITY),
            report().copy(fpsAverage = -1.0), report().copy(fpsMax = 1001.0),
            report().copy(fpsMin = 62.0), report().copy(fpsAverage = 62.0)
        )
        for (bad in invalid) {
            assertThrows(IllegalArgumentException::class.java) { store.record(true, bad) }
            assertEquals(before, files())
        }
    }

    @Test fun turningCollectionOffLeavesEarlierReportsUnchanged() {
        val store = store()
        store.record(true, report())
        val before = files()
        assertFalse(store.record(false, report(2)))
        assertEquals(before, files())
        assertEquals(listOf(report()), store.read())
    }

    @Test fun exportHasOnlyAggregateMetadataAndFixedFailureOutcome() {
        val store = store()
        val failure = report().copy(status = NativeDiagnosticStatus.FAILED)
        store.record(true, failure)
        assertEquals(listOf(failure), store.read())
        val exported = JSONObject(store.export().toString(Charsets.UTF_8))
        val row = exported.getJSONArray("reports").getJSONObject(0)
        assertEquals(aggregateFields, row.keys().asSequence().toSet())
        assertEquals("failed", row.getString("status"))
        assertEquals("CPH2025", row.getString("deviceModel"))
        assertEquals(1000L, row.getLong("durationMs"))
        assertEquals(1L, row.getLong("audioUnderruns"))
    }

    @Test fun untrustedPrivateFieldsAreRejectedRatherThanIncludedInAnExport() {
        val store = store()
        store.record(true, report())
        val canonical = storeFile.readText()
        for (field in listOf("gameId", "title", "uri", "contentHash", "input", "coreLogs", "accounts", "exception", "timestamp")) {
            val modified = JSONObject(canonical)
            modified.getJSONArray("reports").getJSONObject(0).put(field, "private value must never be exported")
            storeFile.writeText(modified.toString())
            val before = files()
            assertThrows(IllegalArgumentException::class.java) { store.read() }
            assertThrows(IllegalArgumentException::class.java) { store.export() }
            assertThrows(IllegalArgumentException::class.java) { store.record(true, report(2)) }
            assertEquals(before, files())
        }
    }

    @Test fun malformedUnboundedAndWrongTypedStorageIsRejectedBeforeExportOrReplacement() {
        val store = store()
        store.record(true, report())
        val canonical = storeFile.readText()
        fun changed(change: (JSONObject) -> Unit) = JSONObject(canonical).also(change).toString()
        val malformed = listOf(
            "", "[]", "{", canonical + " trailing", " ".repeat(NativeDiagnostics.MAX_STORE_BYTES + 1),
            "[".repeat(17) + "0" + "]".repeat(17),
            changed { it.put("schema", 2) }, changed { it.put("schema", "1") }, changed { it.put("unknown", true) },
            changed { it.put("reports", JSONObject()) },
            changed { root -> root.put("reports", JSONArray((1..21).map { JSONObject(canonical).getJSONArray("reports").getJSONObject(0) })) },
            changed { it.getJSONArray("reports").getJSONObject(0).put("frames", 1.5) },
            changed { it.getJSONArray("reports").getJSONObject(0).put("fpsMin", "59.0") },
            changed { it.getJSONArray("reports").getJSONObject(0).put("status", "exception: private details") },
            changed { it.getJSONArray("reports").getJSONObject(0).put("deviceModel", "A".repeat(NativeDiagnostics.MAX_REPORT_BYTES)) },
            changed { it.getJSONArray("reports").getJSONObject(0).remove("coreId") }
        )
        for (bad in malformed) {
            storeFile.writeText(bad)
            val before = files()
            assertThrows(IllegalArgumentException::class.java) { store.read() }
            assertThrows(IllegalArgumentException::class.java) { store.export() }
            assertThrows(IllegalArgumentException::class.java) { store.record(true, report(2)) }
            assertEquals(before, files())
        }
    }

    @Test fun interruptedAtomicReplacementRetainsTheLastCompleteReportSet() {
        val store = store()
        store.record(true, report())
        val partial = AtomicFile(storeFile).startWrite()
        partial.write("{\"schema\":1,\"reports\":[".toByteArray())
        partial.close() // Process death before finishWrite/failWrite.
        assertEquals(listOf(report()), store.read())
        assertEquals(1, JSONObject(store.export().toString(Charsets.UTF_8)).getJSONArray("reports").length())
    }

    @Test fun concurrentStoreInstancesDoNotLoseReportsOrExposePartialJson() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = (0..1).map { worker -> executor.submit {
                repeat(10) { index -> NativeDiagnostics(directory).record(true, report(worker * 10 + index + 1)) }
            } }
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            val reports = store().read()
            assertEquals(20, reports.size)
            assertEquals((1..20).map { it * 60L }.toSet(), reports.map { it.frames }.toSet())
        } finally { executor.shutdownNow() }
    }
}
