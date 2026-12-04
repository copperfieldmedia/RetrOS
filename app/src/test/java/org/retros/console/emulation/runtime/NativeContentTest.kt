package org.retros.console.emulation.runtime

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NativeContentTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val allowed = setOf("gb", "gbc")

    private fun content(bytes: ByteArray): Uri {
        val uri = Uri.parse("content://org.retros.tests/content-${System.nanoTime()}")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { bytes.inputStream() }
        return uri
    }

    private fun stage(bytes: ByteArray, extension: String = "zip") = NativeContent.stage(context, content(bytes), "../../untrusted-game-id", extension, allowed)

    private fun stagedFiles(): Map<String, String> {
        val directory = File(context.cacheDir, "native-content")
        return directory.walkTopDown().filter { it.isFile }.associate { it.relativeTo(directory).path to digest(it.readBytes()) }
    }

    private fun zip(entries: List<Pair<String, ByteArray>>, stored: Boolean = false): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, payload) in entries) {
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = payload.size.toLong()
                    entry.compressedSize = payload.size.toLong()
                    entry.crc = CRC32().apply { update(payload) }.value
                }
                zip.putNextEntry(entry)
                zip.write(payload)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun rejectWithoutStaging(bytes: ByteArray, extension: String = "zip") {
        val before = stagedFiles()
        assertThrows(Exception::class.java) { stage(bytes, extension) }
        assertEquals("Validation failure must not create or overwrite staged files", before, stagedFiles())
    }

    private val megaDriveFormats = setOf("md", "gen", "bin", "smd")

    @Test fun achievementChecksReclaimOldCopiesAndReleaseLargeDsArchives() {
        val root = File(context.cacheDir, "achievement-discs").apply { mkdirs() }
        val old = File(root, "a".repeat(24) + "-123.disc").apply { mkdir() }
        File(old, "game.nds").writeText("old staging copy")
        val unrelated = File(root, "keep.txt").apply { writeText("keep") }
        val gameCache = File(context.cacheDir, "native-content").apply { mkdirs() }
        val game = File(gameCache, "active.nds").apply { writeText("playing") }
        val folder = org.retros.console.online.RomAchievements.archiveDirectory(context)
        assertFalse(old.exists())
        assertEquals("keep", unrelated.readText())

        val bytes = ByteArrayOutputStream()
        val block = ByteArray(1024 * 1024)
        ZipOutputStream(bytes).use { out ->
            out.putNextEntry(ZipEntry("Game.nds"))
            repeat(97) { out.write(block) }
            out.closeEntry()
        }
        val staged = NativeDiscContent.stageDsArchive(context, content(bytes.toByteArray()), "ds-achievement", folder)
        assertEquals(97L * block.size, File(staged.path).length())
        staged.cleanup()
        assertFalse(File(staged.path).exists())
        assertTrue(folder.listFiles().orEmpty().isEmpty())
        assertEquals("playing", game.readText())
    }

    @Test fun ps1DiscArchiveUsesStreamedStagingAndCleansUp() {
        val before=stagedFiles();val bytes=ByteArray(1024){it.toByte()}
        val disc=NativeContent.stage(context,content(zip(listOf("Disc.img" to bytes))),"ps1-archive","zip",setOf("cue","img","bin"),disc=true)
        assertTrue(disc.bytes.isEmpty());assertEquals(digest(bytes),disc.sha256)
        assertArrayEquals(bytes,File(disc.path).readBytes())
        disc.cleanup();assertEquals(before,stagedFiles())
    }
    @Test fun brokenSevenZipCleansAllPartialFilesWithoutChangingOtherSessions() {
        val other=stage(byteArrayOf(1,2,3),"gb")
        try {
            val before=stagedFiles()
            assertThrows(Exception::class.java) {NativeContent.stage(context,content(byteArrayOf(1,2,3)),"bad-disc","7z",setOf("cue","img"),disc=true)}
            assertEquals(before,stagedFiles())
        }finally{other.cleanup()}
    }
    @Test fun cancellingDiscPreparationRemovesPartialContent() {
        val before=stagedFiles();var reports=0
        val archive=zip(listOf("Disc.img" to ByteArray(2*1024*1024){it.toByte()}))
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            NativeContent.stage(context,content(archive),"cancelled-disc","zip",setOf("cue","img"),disc=true,
                onProgress={reports++},cancelled={reports>0})
        }
        assertTrue(reports>0);assertEquals(before,stagedFiles())
    }

    private fun writeBigEndian(bytes: ByteArray, offset: Int, value: Int) {
        for (index in 0..3) bytes[offset + index] = (value ushr (24 - index * 8)).toByte()
    }

    /** Generated non-playable bytes exercise both halves and more than one interleaved block. */
    private fun rawMegaDrive(): ByteArray = ByteArray(2 * 16 * 1024) { ((it * 31 + (it ushr 8)) and 255).toByte() }.apply {
        "SEGA GENESIS".toByteArray(Charsets.US_ASCII).copyInto(this, 0x100)
        writeBigEndian(this, 0x1a0, 0)
        writeBigEndian(this, 0x1a4, size - 1)
    }

    private fun smd(raw: ByteArray = rawMegaDrive(), malformedHeader: Boolean = false): ByteArray = ByteArray(raw.size + 512).apply {
        this[0] = (raw.size / (16 * 1024)).toByte()
        this[1] = 3
        this[8] = 0xaa.toByte()
        this[9] = 0xbb.toByte()
        if (malformedHeader) {
            // A damaged reserved byte prevents BlastEm from recognizing this copier header.
            this[2] = 0x3d
            this[3] = 0xf8.toByte()
        }
        for (block in raw.indices step 16 * 1024) for (index in 0 until 8192) {
            this[512 + block + index] = raw[block + index * 2 + 1]
            this[512 + block + 8192 + index] = raw[block + index * 2]
        }
    }

    private fun stageMegaDrive(bytes: ByteArray, extension: String = "smd", formats: Set<String> = megaDriveFormats) =
        NativeContent.stage(context, content(bytes), "generated-smd-fixture", extension, formats)

    @Test fun rawAndSingleGameArchivesStageExactBytesUnderAnOpaquePrivateName() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val raw = stage(bytes, "gb")
        val archived = stage(zip(listOf("folder/" to byteArrayOf(), "notes.txt" to byteArrayOf(9), "folder/Game.GBC" to bytes)))
        try {
            for (staged in listOf(raw, archived)) {
                val file = File(staged.path)
                assertEquals(File(context.cacheDir, "native-content").canonicalFile, file.parentFile!!.canonicalFile)
                assertFalse(file.name.contains("Game"))
                assertFalse(file.name.contains("untrusted"))
                assertArrayEquals(bytes, staged.bytes)
                assertArrayEquals(bytes, file.readBytes())
                assertEquals(digest(bytes), staged.sha256)
            }
            assertTrue(raw.path.endsWith(".gb"))
            assertTrue(archived.path.endsWith(".gbc"))
            assertNotEquals(raw.path, archived.path)
        } finally { File(raw.path).delete(); File(archived.path).delete() }
    }

    @Test fun malformedSmdCopierHeaderNormalizesOnlyThePrivateCopyToVerifiedRawBytes() {
        val raw = rawMegaDrive()
        val source = smd(raw, malformedHeader = true)
        val sourceBefore = source.copyOf()
        val staged = stageMegaDrive(source)
        try {
            assertTrue(staged.path.endsWith(".bin"))
            assertArrayEquals(raw, staged.bytes)
            assertArrayEquals(raw, File(staged.path).readBytes())
            assertEquals(digest(raw), staged.sha256)
            assertNotEquals(digest(source), staged.sha256)
            assertArrayEquals("The source content is never repaired in place", sourceBefore, source)
        } finally { File(staged.path).delete() }
    }

    @Test fun recognizedNonSplitSmdRetainsItsExactBytesAndSaveIdentity() {
        val source = smd()
        val staged = stageMegaDrive(source)
        try {
            assertTrue(staged.path.endsWith(".smd"))
            assertArrayEquals(source, staged.bytes)
            assertArrayEquals(source, File(staged.path).readBytes())
            assertEquals(digest(source), staged.sha256)
        } finally { File(staged.path).delete() }
    }

    @Test fun rawCartridgesNamedSmdKeepTheirContentIdentityInsideOrOutsideAZip() {
        val raw = rawMegaDrive()
        for ((bytes, extension) in listOf(raw to "smd", zip(listOf("Sonic.smd" to raw)) to "zip")) {
            val staged = stageMegaDrive(bytes, extension)
            try {
                assertTrue(staged.path.endsWith(".bin"))
                assertArrayEquals(raw, staged.bytes)
                assertEquals(digest(raw), staged.sha256)
            } finally { staged.cleanup() }
        }
        assertThrows(IllegalArgumentException::class.java) { stageMegaDrive(raw.copyOf(raw.size - 2)) }
        assertThrows(IllegalArgumentException::class.java) { stageMegaDrive(raw, formats=setOf("smd")) }
    }

    @Test fun knownSplitAndUnverifiableSmdContainersAreRejectedBeforeStaging() {
        val valid = smd()
        val damaged = smd(malformedHeader = true)
        val split = valid.copyOf().apply { this[2] = 1 }
        val invalid = listOf(
            split,
            valid.copyOf(511), valid.copyOf(512), valid.copyOf(valid.size - 1),
            damaged.copyOf(damaged.size - 1), damaged + byteArrayOf(0),
            smd(rawMegaDrive().apply { this[0x100] = 'X'.code.toByte() }, malformedHeader = true),
            smd(rawMegaDrive().apply { writeBigEndian(this, 0x1a0, 1) }, malformedHeader = true),
            smd(rawMegaDrive().apply { writeBigEndian(this, 0x1a4, size) }, malformedHeader = true),
            smd(rawMegaDrive().apply { writeBigEndian(this, 0x1a4, -1) }, malformedHeader = true)
        )
        val before = stagedFiles()
        for (source in invalid) {
            val failure = assertThrows(IllegalArgumentException::class.java) { stageMegaDrive(source) }
            if (source === split) assertTrue(failure.message!!.startsWith("Split SMD files are not supported."))
            else assertTrue(failure.message!!.startsWith("Unsupported SMD container."))
            assertEquals(before, stagedFiles())
        }
    }

    @Test fun zippedSmdUsesTheSameNormalizationAndPreservesRecognizedContainerIdentity() {
        val raw = rawMegaDrive()
        for (malformed in listOf(false, true)) {
            val source = smd(raw, malformed)
            val archive = zip(listOf("notes.txt" to byteArrayOf(9), "Games/Generated.SMD" to source))
            val originalArchive = archive.copyOf()
            val staged = stageMegaDrive(archive, "zip")
            try {
                val expected = if (malformed) raw else source
                assertTrue(staged.path.endsWith(if (malformed) ".bin" else ".smd"))
                assertArrayEquals(expected, staged.bytes)
                assertEquals(digest(expected), staged.sha256)
                assertArrayEquals(originalArchive, archive)
            } finally { File(staged.path).delete() }
        }
    }

    @Test fun smdNormalizationRequiresRawBinPermissionAndNeverReinterpretsOtherExtensions() {
        val damaged = smd(malformedHeader = true)
        val before = stagedFiles()
        assertThrows(IllegalArgumentException::class.java) { stageMegaDrive(damaged, formats = setOf("smd")) }
        assertEquals(before, stagedFiles())
        val explicitRaw = stageMegaDrive(damaged, "bin")
        val recognized = stageMegaDrive(smd(), formats = setOf("smd"))
        try {
            assertArrayEquals(damaged, explicitRaw.bytes)
            assertEquals(digest(damaged), explicitRaw.sha256)
            assertTrue(recognized.path.endsWith(".smd"))
        } finally { File(explicitRaw.path).delete(); File(recognized.path).delete() }
    }

    @Test fun traversalAbsoluteWindowsAndBackslashArchiveNamesAreRejected() {
        for (name in listOf("../escape.gb", "safe/../../escape.gb", "/absolute.gb", "C:/escape.gb", "folder\\escape.gb")) {
            rejectWithoutStaging(zip(listOf(name to byteArrayOf(1))))
        }
    }

    @Test fun multipleGamesUnsupportedOnlyAndEmptyContentNeverLeaveAStagedFile() {
        rejectWithoutStaging(zip(listOf("first.gb" to byteArrayOf(1), "second.gbc" to byteArrayOf(2))))
        rejectWithoutStaging(zip(listOf("manual.txt" to byteArrayOf(1))))
        rejectWithoutStaging(zip(listOf("empty.gb" to byteArrayOf())))
        rejectWithoutStaging(byteArrayOf(), "gb")
    }

    @Test fun entryCountAndNameBoundsRejectTheEntireArchiveBeforeStaging() {
        val entries = listOf("game.gb" to byteArrayOf(1)) + (1..128).map { "metadata/$it.txt" to byteArrayOf() }
        rejectWithoutStaging(zip(entries))
        rejectWithoutStaging(zip(listOf(("a".repeat(1022) + ".gb") to byteArrayOf(1))))
    }

    @Test fun compressedNonGameMembersStillCountTowardTheAggregateExpansionLimit() {
        val halfLimit = ByteArray(NativeContent.MAX_BYTES / 2)
        val compressed = zip(listOf("first.bin" to halfLimit, "second.bin" to halfLimit, "game.gb" to byteArrayOf(1)))
        assertTrue("The compressed size must not substitute for the expansion limit", compressed.size < 128 * 1024)
        rejectWithoutStaging(compressed)
    }

    @Test fun invalidZipTruncatedPayloadAndCrcFailureDoNotPublishPartialContent() {
        val name = "game.gb"
        val valid = zip(listOf(name to byteArrayOf(10, 20, 30, 40)), stored = true)
        val payloadOffset = 30 + name.toByteArray(Charsets.UTF_8).size
        val corrupt = valid.copyOf().apply { this[payloadOffset] = (this[payloadOffset].toInt() xor 0x7f).toByte() }
        rejectWithoutStaging(byteArrayOf(1, 2, 3))
        rejectWithoutStaging(valid.copyOf(payloadOffset + 2))
        rejectWithoutStaging(corrupt)
    }

    @Test fun revokedSafPermissionAndInterruptedReadsPreserveExistingStaging() {
        val retained = stage(byteArrayOf(7, 8), "gb")
        try {
            val before = stagedFiles()
            val revoked = Uri.parse("content://org.retros.tests/revoked")
            shadowOf(context.contentResolver).registerInputStreamSupplier(revoked) { throw SecurityException("Revoked test grant") }
            assertThrows(SecurityException::class.java) { NativeContent.stage(context, revoked, "game", "gb", allowed) }
            assertEquals(before, stagedFiles())

            val closed = AtomicBoolean()
            val interrupted = Uri.parse("content://org.retros.tests/interrupted")
            shadowOf(context.contentResolver).registerInputStreamSupplier(interrupted) {
                object : InputStream() {
                    private var first = true
                    override fun read(): Int = throw IOException("Interrupted test storage")
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (!first) throw IOException("Interrupted test storage")
                        first = false
                        buffer[offset] = 1
                        return 1
                    }
                    override fun close() { closed.set(true) }
                }
            }
            assertThrows(IOException::class.java) { NativeContent.stage(context, interrupted, "game", "gb", allowed) }
            assertTrue(closed.get())
            assertEquals(before, stagedFiles())
        } finally { File(retained.path).delete() }
    }

    @Test fun unsupportedSchemesAndExtensionsCannotOpenArbitraryFilesOrReadProviders() {
        val before = stagedFiles()
        for (uri in listOf("file:///data/local/tmp/game.gb", "https://example.invalid/game.gb", "retros-test://other")) {
            assertThrows(IllegalArgumentException::class.java) { NativeContent.stage(context, Uri.parse(uri), "game", "gb", allowed) }
        }
        val opened = AtomicBoolean()
        val uri = Uri.parse("content://org.retros.tests/unsupported")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { opened.set(true); byteArrayOf(1).inputStream() }
        assertThrows(IllegalArgumentException::class.java) { NativeContent.stage(context, uri, "game", "so", allowed) }
        assertFalse(opened.get())
        assertEquals(before, stagedFiles())
    }
}
