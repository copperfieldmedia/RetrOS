package org.retros.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.retros.console.model.Game
import org.retros.console.online.RomAchievements

class AchievementScanStampTest {
    @Test fun reusesUnchangedContentAfterReorderingAndPlaytimeChanges() {
        val a=Game("1","Alpha","ps2",relativePath="Alpha.iso",size=1024)
        val b=Game("2","Beta","psx",relativePath="Beta.cue",size=2048)
        val stamp=RomAchievements.scanStamp(listOf(a,b))
        assertEquals(stamp,RomAchievements.scanStamp(listOf(b.copy(lastPlayed=99),a.copy(favourite=true))))
        assertNotEquals(stamp,RomAchievements.scanStamp(listOf(a,b.copy(modified=5))))
        assertNotEquals(stamp,RomAchievements.scanStamp(listOf(a)))
    }
    @Test fun savesTheIdentityActuallyAppliedByTheScan() {
        val g=Game("1","Alpha","ps2")
        val expected=RomAchievements.scanStamp(listOf(g.copy(raHash="disc",raGameId=12)))
        assertEquals(expected,RomAchievements.scanStamp(listOf(g),mapOf("1" to ("disc" to 12))))
        assertNotEquals(expected,RomAchievements.scanStamp(listOf(g)))
    }
}
