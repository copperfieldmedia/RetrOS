package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test

class AchievementNoticesTest {
    @Test fun errorsAndEmptySetsNeverAnnounceAConnection() {
        for(event in listOf(arrayOf("status","RetroAchievements sign-in failed."),arrayOf("connected","2","Game","0","0"),
            arrayOf("token","fixture"),arrayOf("award","0","Title"),emptyArray()))
            assertNull(AchievementNotice.from(event))
    }
    @Test fun reconnectsAndRepeatAwardsLeaveOtherQueuedUnlocksIntact() {
        val queue=AchievementNotices()
        val connected=AchievementNotice.from(arrayOf("connected","1","Game","4","8"))!!
        val award=AchievementNotice.from(arrayOf("award","1","Victory","Finish the race.","00001","5"))!!
        val other=AchievementNotice.from(arrayOf("award","2","Perfect lap","Avoid every wall.","invalid","10"))!!
        assertEquals("00001",(award as AchievementNotice.Unlock).badge)
        assertEquals("",(other as AchievementNotice.Unlock).badge)
        for(event in listOf(connected,award,connected,other,award))queue.offer(event)
        assertEquals(connected,queue.head.value)
        queue.dismiss(connected);queue.dismiss(connected)
        assertEquals(award,queue.head.value)
        queue.dismiss(award)
        assertEquals(other,queue.head.value)
        queue.dismiss(other);queue.offer(award)
        assertNull(queue.head.value)
    }
}
