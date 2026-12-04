package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.transfer.TransferProtocol
import java.io.ByteArrayInputStream
import java.util.Base64

/** Untrusted-wire boundaries only; these do not claim TLS, SAF, or LAN integration coverage. */
class TransferProtocolTest {
    private fun encoded(path: String) = encoded(path.toByteArray(Charsets.UTF_8))
    private fun encoded(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun request(headers: String, method: String = "PUT") = TransferProtocol.request(
        ByteArrayInputStream("$method /v1/file HTTP/1.1\r\n$headers\r\n".toByteArray(Charsets.US_ASCII))
    )
    private fun rejectedPath(path: String) {
        assertThrows("Unsafe path was accepted: ${path.replace("\u0000", "<NUL>")}", IllegalArgumentException::class.java) {
            TransferProtocol.path(encoded(path))
        }
    }

    @Test fun sharedTransferFormatsCoverExistingAndFutureGamesWithoutAddingLaunchProviders() {
        assertTrue(TransferProtocol.extensions.containsAll(org.retros.console.model.Systems.knownExtensions))
        assertTrue(TransferProtocol.extensions.containsAll(listOf("3ds","nsp","xci","atr","hdf","d88","wad","vpk","dat","p8","jar")))
        assertFalse("exe" in TransferProtocol.extensions)
        assertEquals(191,org.retros.console.library.RomFolderCatalog.imported.size)
        assertTrue(org.retros.console.library.RomFolderCatalog.names.containsAll(listOf("Sony PlayStation 2","Nintendo Game Boy Advance","Capcom Play System II")))
        org.retros.console.library.RomFolderCatalog.names.forEach { assertFalse(TransferProtocol.useSystemAlias(it.uppercase())) }
        assertFalse(TransferProtocol.useSystemAlias("Sony PlayStation"))
        assertTrue(TransferProtocol.useSystemAlias("PlayStation 1"))
    }
    @Test fun parsesLengthAndCaseInsensitiveHeadersWithoutConsumingFileBytes() {
        val body = byteArrayOf(0, 13, 10, 127, -1, 42)
        val head = "PUT /v1/file HTTP/1.1\r\nHost: console\r\ncOnTeNt-LeNgTh: ${body.size}\r\nAuthorization: Bearer test\r\n\r\n"
        val input = ByteArrayInputStream(head.toByteArray(Charsets.US_ASCII) + body)
        val parsed = TransferProtocol.request(input)
        assertEquals("PUT", parsed.method)
        assertEquals("/v1/file", parsed.path)
        assertEquals(body.size.toLong(), parsed.length)
        assertEquals("Bearer test", parsed.headers["authorization"])
        assertArrayEquals(body, input.readBytes())
    }

    @Test fun statusMayOmitLengthButUploadMustProvideIt() {
        assertEquals(0L, request("Host: console\r\n", "GET").length)
        assertThrows(IllegalArgumentException::class.java) { request("Host: console\r\n") }
        assertEquals(0L, request("Content-Length: 0\r\n").length)
        assertEquals(TransferProtocol.MAX_FILE_BYTES, request("Content-Length: ${TransferProtocol.MAX_FILE_BYTES}\r\n").length)
    }

    @Test fun explicitMalformedLengthsAreRejectedEvenOnStatusRequests() {
        listOf("", "garbage", "-1", "+1", "1.5", "1,1", "9223372036854775808", (TransferProtocol.MAX_FILE_BYTES + 1).toString()).forEach { length ->
            listOf("PUT", "GET").forEach { method ->
                assertThrows("Accepted $method length '$length'", IllegalArgumentException::class.java) {
                    request("Content-Length: $length\r\n", method)
                }
            }
        }
    }

    @Test fun duplicateLengthAndAuthorizationCannotBeHiddenByHeaderCase() {
        listOf(
            "Content-Length: 1\r\ncontent-length: 2\r\n",
            "Content-Length: 0\r\nAuthorization: Bearer first\r\naUTHORIZATION: Bearer second\r\n"
        ).forEach { assertThrows(IllegalArgumentException::class.java) { request(it) } }
    }

    @Test fun ambiguousStreamingFramingAndExpectAreRejected() {
        listOf("Transfer-Encoding: chunked", "transfer-encoding: identity", "Expect: 100-continue").forEach { extra ->
            assertThrows(IllegalArgumentException::class.java) { request("Content-Length: 1\r\n$extra\r\n") }
        }
    }

    @Test fun requiresCompleteCrLfHeadersAndRejectsEmbeddedControls() {
        val invalid = listOf(
            "PUT /v1/file HTTP/1.1\nContent-Length: 0\n\n",
            "PUT /v1/file HTTP/1.1\r\nContent-Length: 0\r\n",
            "PUT /v1/file HTTP/1.1\r\nContent-Length: 0\r\nX-Name: before\rafter\r\n\r\n",
            "PUT /v1/file HTTP/1.1\r\nContent-Length: 0\r\nX-Name: before\u0000after\r\n\r\n",
            "PUT /v1/file HTTP/1.1\r\nContent-Length: 0\r\n folded-header\r\n\r\n",
            "PUT /v1/file HTTP/2\r\nContent-Length: 0\r\n\r\n"
        )
        invalid.forEach { raw ->
            assertThrows(IllegalArgumentException::class.java) {
                TransferProtocol.request(raw.toByteArray(Charsets.US_ASCII).inputStream())
            }
        }
    }

    @Test fun headerLimitStopsUnboundedInputBeforeReadingPayload() {
        assertThrows(IllegalArgumentException::class.java) {
            request("Content-Length: 0\r\nX-Padding: ${"a".repeat(16384)}\r\n")
        }
    }

    @Test fun nestedUnicodeDiscNamesSurviveExactly() {
        val paths = listOf("PSX/Disc 1/My Game.cue", "PSX/Disc 1/Track 01.bin", "PSX/Game Set.m3u", "日本語/ゲーム (Europe).nes", "a%2Fb.nes")
        paths.forEach { assertEquals(it, TransferProtocol.path(encoded(it)).joinToString("/")) }
        assertEquals("界".repeat(80) + ".nes", TransferProtocol.path(encoded("界".repeat(80) + ".nes")).single())
    }

    @Test fun traversalAbsoluteEmptyAndReservedPartialPathsAreRejected() {
        listOf("", "/game.nes", "../game.nes", "set/../game.nes", "./game.nes", "set//game.nes", "set/", "C:/games/a.nes", "set\\a.nes", "set/   /a.nes", "set/.retros-part-private", ".retros-part-private/game.nes").forEach(::rejectedPath)
    }

    @Test fun pathsThatProviderWouldSanitizeOrTruncateAreRejected() {
        listOf("set/zero\u0000.nes", "set/delete\u007f.nes", "set/name?.nes", "set/a*b.nes", "set/<bad>.nes", "set/quote\".nes", "set/pipe|.nes", "a".repeat(181), "界".repeat(84) + ".nes").forEach(::rejectedPath)
    }

    @Test fun depthAndTotalPathLengthAreBounded() {
        val allowed = (List(11) { "d" } + "game.nes").joinToString("/")
        assertEquals(12, TransferProtocol.path(encoded(allowed)).size)
        rejectedPath((List(12) { "d" } + "game.nes").joinToString("/"))
        rejectedPath((List(11) { "d".repeat(46) } + "game.nes").joinToString("/"))
        assertThrows(IllegalArgumentException::class.java) { TransferProtocol.path("A".repeat(2049)) }
    }

    @Test fun malformedBase64AndUtf8CannotSilentlyChangeAFilename() {
        assertThrows(IllegalArgumentException::class.java) { TransferProtocol.path("%%%") }
        // An overlong slash, a truncated multibyte sequence, and an unpaired surrogate encoding.
        listOf(byteArrayOf(0xc0.toByte(), 0xaf.toByte()), byteArrayOf(0xe2.toByte(), 0x82.toByte()), byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte())).forEach { malformed ->
            assertThrows(Exception::class.java) {
                TransferProtocol.path(encoded("set/".toByteArray() + malformed + ".nes".toByteArray()))
            }
        }
    }

    @Test fun checksumUsesSha256AndAuthenticationRequiresTheWholeToken() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TransferProtocol.digest("abc".toByteArray()))
        assertTrue(TransferProtocol.same("Bearer abc", "Bearer abc"))
        assertFalse(TransferProtocol.same("Bearer abc", "Bearer ab"))
        assertFalse(TransferProtocol.same("Bearer abc", "Bearer abC"))
        assertFalse(TransferProtocol.same("Bearer abc", "Bearer abc\u0000"))
    }
}
