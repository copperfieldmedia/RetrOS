package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NativeSessionBatteryTest {
    private val original = mapOf("ram" to byteArrayOf(1, 2, 3, 4), "rtc" to byteArrayOf(5, 6))
    private val incoming = mapOf("ram" to byteArrayOf(11, 12, 13, 14), "rtc" to byteArrayOf(15, 16))

    private data class Fixture(val session: NativeSession, val store: SessionStorage, val uri: Uri, val backend: MemoryBackend)

    private suspend fun fixture(backend: MemoryBackend, payloads: Map<String, ByteArray> = incoming,
                                stored: Map<String, ByteArray> = original, expectReady: Boolean = true): Fixture {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val core = NativeRuntime.manifest(context).cores.first { it.id == "sameboy" }
        val bytes = ByteArray(256) { it.toByte() } // Only data for the injected backend, not a playable ROM.
        val id = "battery-fault-${System.nanoTime()}"
        val content = Uri.parse("content://org.retros.tests/$id.gb")
        shadowOf(context.contentResolver).registerInputStreamSupplier(content) { bytes.inputStream() }
        val store = SessionStorage(File(context.filesDir, "native-saves"), id, core.id, core.version, commit = core.commit, contentHash = digest(bytes))
        if (stored.isNotEmpty()) {
            store.commitBattery(stored)
            store.commitBattery(stored) // Retain an independently readable previous pair as well.
        }
        val exported = SessionStorage(File(context.cacheDir, "battery-import-fixtures"), "other-library-$id", core.id, core.version, commit = core.commit, contentHash = digest(bytes))
        exported.commitBattery(payloads)
        val encoded = exported.exportBattery()
        val backup = Uri.parse("content://org.retros.tests/$id.rsave")
        shadowOf(context.contentResolver).registerInputStreamSupplier(backup) { encoded.inputStream() }
        // Each injected fault is an independent scenario, not a crash-loop guard test.
        NativeSessionGuard(File(context.filesDir, "native-session-health"), core.id).retry()
        val session = NativeSession(context, core, id, content, "gb", emptyMap(), {}, backend, { _, _ -> SilentAudio() })
        withTimeout(5000) { session.status.first { it.ready || it.closed } }
        check(session.status.value.ready == expectReady) { "Unexpected fake session readiness: ${session.status.value.error}" }
        backend.armed = true
        return Fixture(session, store, backup, backend)
    }

    private fun files(store: SessionStorage) = store.directory.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(store.directory).path to digest(it.readBytes()) }

    private fun assertMemory(expected: Map<String, ByteArray>, backend: MemoryBackend) {
        assertArrayEquals(expected.getValue("ram"), backend.memory.getValue(0))
        assertArrayEquals(expected.getValue("rtc"), backend.memory.getValue(1))
    }

    private suspend fun close(fixture: Fixture) {
        fixture.backend.proceed.countDown()
        fixture.session.exit()
        withTimeout(5000) { fixture.session.status.first { it.closed } }
    }

    @Test fun secondRegionFailureRestoresBothLiveRegionsAndKeepsBothStoredCopies() = runBlocking {
        val fixture = fixture(MemoryBackend(failSecond = true))
        try {
            val before = files(fixture.store)
            fixture.session.importBattery(fixture.uri)
            withTimeout(5000) { fixture.session.status.first { it.message == "The operation failed. Existing saves were kept." } }
            assertMemory(original, fixture.backend)
            assertEquals(4, fixture.backend.importLoads)
            assertEquals(before, files(fixture.store))
            assertNull(fixture.session.status.value.error)
            assertFalse(fixture.session.status.value.closed)
        } finally { close(fixture) }
    }

    @Test fun failedRollbackCannotRunQueuedSaveResetOrFinalBatteryFlush() = runBlocking {
        val backend = MemoryBackend(failSecond = true, failRollback = true, blockFirst = true)
        val fixture = fixture(backend)
        try {
            val before = files(fixture.store)
            fixture.session.importBattery(fixture.uri)
            assertTrue(backend.entered.await(5, TimeUnit.SECONDS))
            fixture.session.save(1)
            fixture.session.reset()
            fixture.session.exit()
            backend.proceed.countDown()
            withTimeout(5000) { fixture.session.status.first { it.closed } }
            assertNotNull(fixture.session.status.value.error)
            assertTrue(fixture.session.status.value.paused)
            assertEquals("Only the pre-import RAM/RTC snapshot may be read", 2, backend.memoryReads)
            assertEquals(0, backend.stateReads)
            assertEquals(0, backend.resets)
            assertEquals(0, backend.frames)
            assertEquals(1, backend.closes)
            assertEquals(before, files(fixture.store))
        } finally { close(fixture) }
    }

    @Test fun storageCommitFailureRollsBackLiveMemoryWithoutReplacingThePriorPair() = runBlocking {
        val fixture = fixture(MemoryBackend())
        // Block AtomicFile's temporary previous-copy path before any existing file is replaced.
        val blocker = File(fixture.store.directory, "battery.rsave.previous.new")
        assertTrue(blocker.mkdir())
        val marker = File(blocker, "retain").apply { writeText("test-only fault") }
        try {
            val before = files(fixture.store)
            fixture.session.importBattery(fixture.uri)
            withTimeout(5000) { fixture.session.status.first { it.message == "The operation failed. Existing saves were kept." } }
            assertMemory(original, fixture.backend)
            assertEquals(4, fixture.backend.importLoads)
            assertEquals(before, files(fixture.store))
            assertArrayEquals(original.getValue("ram"), fixture.store.read("ram")!!.bytes)
            assertArrayEquals(original.getValue("rtc"), fixture.store.read("rtc")!!.bytes)
            assertNull(fixture.session.status.value.error)
        } finally {
            marker.delete()
            blocker.delete()
            close(fixture)
        }
    }

    @Test fun mismatchedRegionNamesOrSizesAreRejectedBeforeNativeMutation() = runBlocking {
        for (payloads in listOf(mapOf("ram" to incoming.getValue("ram")), incoming + ("rtc" to byteArrayOf(1)))) {
            val fixture = fixture(MemoryBackend(), payloads)
            try {
                val before = files(fixture.store)
                fixture.session.importBattery(fixture.uri)
                withTimeout(5000) { fixture.session.status.first { it.message == "This backup does not match the cartridge's save memory." } }
                assertEquals(0, fixture.backend.importLoads)
                assertMemory(original, fixture.backend)
                assertEquals(before, files(fixture.store))
                assertNull(fixture.session.status.value.error)
            } finally { close(fixture) }
        }
    }

    @Test fun successfulImportChangesLiveMemoryAndCommitsOneRecoverablePair() = runBlocking {
        val fixture = fixture(MemoryBackend())
        try {
            fixture.session.importBattery(fixture.uri)
            withTimeout(5000) { fixture.session.status.first { it.message.startsWith("Battery backup verified and restored.") } }
            assertMemory(incoming, fixture.backend)
            assertArrayEquals(incoming.getValue("ram"), fixture.store.read("ram")!!.bytes)
            assertArrayEquals(incoming.getValue("rtc"), fixture.store.read("rtc")!!.bytes)
            val previous = fixture.store.decodeBattery(File(fixture.store.directory, "battery.rsave.previous").readBytes())
            assertArrayEquals(original.getValue("ram"), previous.getValue("ram"))
            assertArrayEquals(original.getValue("rtc"), previous.getValue("rtc"))
            assertEquals(2, fixture.backend.importLoads)
        } finally { close(fixture) }
    }

    @Test fun storedRtcDisappearingBeforeFirstFlushStopsQueuedWritesAndPreservesBothCopies() = runBlocking {
        val backend = MemoryBackend().apply {
            reportedSizes = mapOf(1 to 0)
            blockMemoryReadAt = 1
        }
        val fixture = fixture(backend)
        try {
            val before = files(fixture.store)
            fixture.session.exportBattery(fixture.uri)
            assertTrue(backend.entered.await(5, TimeUnit.SECONDS))
            fixture.session.save(1)
            fixture.session.reset()
            fixture.session.exit()
            backend.proceed.countDown()
            withTimeout(5000) { fixture.session.status.first { it.closed } }
            assertTrue(fixture.session.status.value.error!!.contains("save memory changed unexpectedly"))
            assertTrue(fixture.session.status.value.paused)
            assertEquals(2, backend.memoryReads)
            assertEquals(0, backend.stateReads)
            assertEquals(0, backend.resets)
            assertEquals(0, backend.frames)
            assertEquals(1, backend.closes)
            assertEquals(before, files(fixture.store))
            assertArrayEquals(original.getValue("rtc"), fixture.store.read("rtc")!!.bytes)
        } finally { close(fixture) }
    }

    @Test fun rtcFirstObservedInASuccessfulSnapshotCannotDisappearAtFinalFlush() = runBlocking {
        val backend = MemoryBackend().apply { memory[1] = original.getValue("rtc").copyOf() }
        val fixture = fixture(backend, stored = mapOf("ram" to original.getValue("ram")))
        try {
            fixture.session.importBattery(fixture.uri)
            withTimeout(5000) { fixture.session.status.first { it.message.startsWith("Battery backup verified and restored.") } }
            val before = files(fixture.store)
            backend.reportedSizes = mapOf(1 to 0)
            fixture.session.exit()
            withTimeout(5000) { fixture.session.status.first { it.closed } }
            assertTrue(fixture.session.status.value.error!!.contains("save memory changed unexpectedly"))
            assertEquals(4, backend.memoryReads)
            assertEquals(before, files(fixture.store))
            assertArrayEquals(incoming.getValue("rtc"), fixture.store.read("rtc")!!.bytes)
        } finally { close(fixture) }
    }

    @Test fun knownRamOrRtcLengthChangesCannotReplaceCanonicalOrPreviousBatteryData() = runBlocking {
        for ((type, size) in listOf(0 to 0, 0 to 3, 1 to 3)) {
            val backend = MemoryBackend().apply { reportedSizes = mapOf(type to size) }
            val fixture = fixture(backend)
            try {
                val before = files(fixture.store)
                fixture.session.exit()
                withTimeout(5000) { fixture.session.status.first { it.closed } }
                assertTrue(fixture.session.status.value.error!!.contains("save memory changed unexpectedly"))
                assertEquals(2, backend.memoryReads)
                assertEquals(before, files(fixture.store))
            } finally { close(fixture) }
        }
    }

    @Test fun initiallyAbsentOptionalRtcAllowsRamOnlyImportAndCleanFinalFlush() = runBlocking {
        val ramOnly = mapOf("ram" to incoming.getValue("ram"))
        val fixture = fixture(MemoryBackend(), payloads = ramOnly, stored = mapOf("ram" to original.getValue("ram")))
        try {
            fixture.session.importBattery(fixture.uri)
            withTimeout(5000) { fixture.session.status.first { it.message.startsWith("Battery backup verified and restored.") } }
            fixture.session.exit()
            withTimeout(5000) { fixture.session.status.first { it.closed } }
            assertNull(fixture.session.status.value.error)
            assertArrayEquals(incoming.getValue("ram"), fixture.store.read("ram")!!.bytes)
            assertNull(fixture.store.read("rtc"))
            assertEquals(4, fixture.backend.memoryReads)
        } finally { close(fixture) }
    }

    @Test fun storedRtcRejectedByTheCoreIsNotSilentlyDroppedDuringStartup() = runBlocking {
        val fixture = fixture(MemoryBackend(rejectStoredRtc = true), expectReady = false)
        try {
            assertTrue(fixture.session.status.value.closed)
            assertNotNull(fixture.session.status.value.error)
            assertEquals(0, fixture.backend.memoryReads)
            assertArrayEquals(original.getValue("ram"), fixture.store.read("ram")!!.bytes)
            assertArrayEquals(original.getValue("rtc"), fixture.store.read("rtc")!!.bytes)
            val previous = fixture.store.decodeBattery(File(fixture.store.directory, "battery.rsave.previous").readBytes())
            assertArrayEquals(original.getValue("rtc"), previous.getValue("rtc"))
        } finally { close(fixture) }
    }

    private class MemoryBackend(
        private val failSecond: Boolean = false,
        private val failRollback: Boolean = false,
        private val blockFirst: Boolean = false,
        private val rejectStoredRtc: Boolean = false
    ) : NativeBackend {
        @Volatile var armed = false
        @Volatile var reportedSizes: Map<Int, Int> = emptyMap()
        @Volatile var blockMemoryReadAt: Int? = null
        val memory = mutableMapOf<Int, ByteArray>()
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        var importLoads = 0
        var memoryReads = 0
        var stateReads = 0
        var resets = 0
        var frames = 0
        var closes = 0
        override fun create(library: String, system: String, saves: String) = 1L
        override fun option(handle: Long, key: String, value: String) {}
        override fun load(handle: Long, path: String, data: ByteArray) {}
        override fun info(handle: Long) = doubleArrayOf(160.0, 144.0, 160.0 / 144.0, 59.7275, 48000.0)
        override fun frame(handle: Long, audio: ShortArray): Int { frames++; return 0 }
        override fun buttons(handle: Long, value: Int) {}
        override fun surface(handle: Long, surface: Surface?) {}
        override fun saveState(handle: Long): ByteArray { stateReads++; return byteArrayOf(1) }
        override fun loadState(handle: Long, bytes: ByteArray) {}
        override fun saveMemory(handle: Long, type: Int): ByteArray {
            memoryReads++
            if (memoryReads == blockMemoryReadAt) {
                entered.countDown()
                check(proceed.await(5, TimeUnit.SECONDS))
            }
            val bytes = memory[type] ?: byteArrayOf()
            return bytes.copyOf(reportedSizes[type] ?: bytes.size)
        }
        override fun loadMemory(handle: Long, type: Int, bytes: ByteArray) {
            if (!armed && rejectStoredRtc && type == 1) throw IllegalArgumentException("Stored RTC does not match the cartridge")
            if (armed) {
                importLoads++
                if (blockFirst && importLoads == 1) {
                    entered.countDown()
                    check(proceed.await(5, TimeUnit.SECONDS))
                }
            }
            memory[type] = bytes.copyOf() // Deliberately mutate before reporting failure.
            if (armed && ((failSecond && importLoads == 2) || (failRollback && importLoads >= 3))) {
                throw IllegalStateException("Injected partial memory mutation")
            }
        }
        override fun reset(handle: Long) { resets++ }
        override fun close(handle: Long) { closes++ }
    }

    private class SilentAudio : NativeAudioSink {
        override val failure: String? = null
        override val underruns = AtomicInteger()
        override fun offer(samples: ShortArray, size: Int) {}
        override fun play() {}
        override fun pause() {}
        override fun close() {}
    }
}
