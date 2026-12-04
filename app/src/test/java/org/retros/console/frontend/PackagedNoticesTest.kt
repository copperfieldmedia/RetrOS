package org.retros.console.frontend

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.CharacterCodingException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PackagedNoticesTest {
    private val assets get() = ApplicationProvider.getApplicationContext<Context>().assets

    @Test fun inventoryExposesOnlyRealPackagedCoreAndToolchainNotices() = runBlocking {
        val notices = PackagedNotices.inventory(assets)
        assertEquals(PackagedNotices.groups.keys, notices.map { it.group }.toSet())
        assertTrue(notices.any { it.assetPath == "notices/toolchain/android-ndk-r28c-toolchain-NOTICE.txt" })
        assertTrue(notices.none { it.assetPath.contains("gradle", true) })
        assertEquals(notices.size, notices.map { it.assetPath }.distinct().size)
        val full = PackagedNotices.read(assets, "notices/toolchain/android-ndk-r28c-toolchain-NOTICE.txt")
        val pages = noticePages(full)
        assertTrue(pages.size > 50)
        assertEquals(full, pages.joinToString(""))
        assertTrue(pages.all { it.length <= 8000 })
    }

    @Test fun readerRejectsUnknownPathsTraversalAndMissingAssets() = runBlocking {
        for (path in listOf("../LICENSE", "licenses/../core-manifest.json", "core-manifest.json", "notices/unknown/LICENSE.txt",
            "notices/sameboy/../sameboy/SameBoy-LICENSE.txt", "notices/sameboy/missing.txt", "licenses/private.txt")) {
            assertThrows(path, Exception::class.java) { runBlocking { PackagedNotices.read(assets, path) } }
        }
        assertTrue(PackagedNotices.read(assets, "licenses/Apache-2.0.txt").contains("Apache License"))
    }

    @Test fun boundedReaderRejectsOversizeEmptyBinaryAndInvalidUtf8InsteadOfTruncating() {
        assertEquals("four", readBoundedNotice("four".byteInputStream(), 4))
        assertThrows(IllegalArgumentException::class.java) { readBoundedNotice("five!".byteInputStream(), 4) }
        assertThrows(IllegalArgumentException::class.java) { readBoundedNotice(byteArrayOf().inputStream()) }
        assertThrows(IllegalArgumentException::class.java) { readBoundedNotice(byteArrayOf(65, 0).inputStream()) }
        assertThrows(CharacterCodingException::class.java) { readBoundedNotice(byteArrayOf(0xc3.toByte(), 0x28).inputStream()) }
    }

    @Test fun pagesPreserveEveryCharacterIncludingNewlinesAndSurrogatePairs() {
        val text = "a".repeat(127) + "🎮" + "b".repeat(300) + "\r\nCopyright and terms\n".repeat(40)
        val pages = noticePages(text, 128)
        assertEquals(text, pages.joinToString(""))
        assertTrue(pages.all { it.length <= 128 && !Character.isHighSurrogate(it.last()) && !Character.isLowSurrogate(it.first()) })
    }
}
