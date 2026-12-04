package org.retros.console
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.input.AxisNavigator
import org.retros.console.model.*
import org.retros.console.online.readBounded

class DomainTest {
    @Test fun ambiguousFormatsNeverInventAConsole() {
        listOf("game.bin","game.iso","disc.chd","pack.zip","disc.cue","playlist.m3u","game.7z").forEach { assertEquals("unknown",Systems.detect(it)) }
        assertEquals("snes",Systems.detect("GAME.SFC"));assertEquals("psx",Systems.detect("disc.chd","psx"))
    }
    @Test fun cueAndPlaylistReferencesRespectRelativeDirectories() {
        assertEquals(listOf("PSX/Game/Track 01.bin","PSX/Game/music.wav"),DiscReferences.parse("PSX/Game/Game.cue","FILE \"Track 01.bin\" BINARY\nFILE music.wav WAVE"))
        assertEquals(listOf("PSX/Disc 1/game.cue","PSX/Disc 2/game.chd"),DiscReferences.parse("PSX/set.m3u","# comment\nDisc 1/game.cue\nDisc 2/game.chd\n"))
        assertEquals(emptyList<String>(),DiscReferences.parse("set.m3u","../../outside.iso\n/storage/x\nC:\\x.iso"))
    }
    @Test fun sticksHaveDeadzoneInitialDelayAndBoundedRepeat() {
        val axis=AxisNavigator();assertNull(axis.update(.1f,.2f,0));assertEquals(22,axis.update(.9f,0f,1));assertNull(axis.update(.9f,0f,200));assertEquals(22,axis.update(.9f,0f,351));assertNull(axis.update(.9f,0f,352));assertNull(axis.update(0f,0f,353));assertEquals(19,axis.update(0f,-.9f,354))
    }
    @Test fun fileReadsEnforceActualByteLimit() { assertArrayEquals(byteArrayOf(1,2,3),readBounded(byteArrayOf(1,2,3).inputStream(),3));assertThrows(Exception::class.java) {readBounded(ByteArray(100).inputStream(),99)} }
    @Test fun catalogHasDistinctIdsAndNoBundledRomData() { assertEquals(Systems.all.size,Systems.all.map {it.id}.toSet().size);assertTrue(DemoLibrary.games.all {it.demo && it.uri.isEmpty()});assertEquals(DemoLibrary.games.size,DemoLibrary.games.map {it.id}.toSet().size) }
}
