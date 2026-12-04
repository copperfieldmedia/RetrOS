package org.retros.console
import org.junit.Assert.*
import org.junit.Test
import org.retros.console.input.HoldChord

class HoldChordTest {
    private val combo=setOf(108,109)
    @Test fun requiresHoldAndAllReleasesBeforeFiringAgain() {
        val h=HoldChord();h.key(108,1,true,0,100,combo);h.key(109,1,true,0,150,combo)
        assertFalse(h.ready(1349,combo,1200));assertTrue(h.ready(1350,combo,1200));assertFalse(h.ready(1500,combo,1200))
        h.key(108,1,false,0,1501,combo);h.key(108,1,true,0,1600,combo);assertFalse(h.ready(3000,combo,1200))
        h.key(109,1,false,0,3100,combo);h.key(108,1,false,0,3101,combo)
        h.key(109,1,true,0,3200,combo);h.key(108,1,true,0,3300,combo);assertTrue(h.ready(4500,combo,1200))
    }
    @Test fun differentControllersCannotCombineOrReleaseEachOthersButtons() {
        val h=HoldChord();h.key(108,1,true,0,100,combo);h.key(109,2,true,0,150,combo);assertFalse(h.ready(2000,combo,1200))
        h.key(109,1,true,0,2100,combo);h.key(108,2,false,0,2200,combo);assertTrue(h.ready(3300,combo,1200))
    }
    @Test fun repeatsEarlyReleaseResetAndStaleKeysDoNotTrigger() {
        val h=HoldChord();h.key(108,1,true,0,100,combo);h.key(109,1,true,1,200,combo);assertFalse(h.ready(1500,combo,1200))
        h.reset();h.key(108,1,true,0,4000,combo);h.key(109,1,true,0,4100,combo);h.key(108,1,false,0,4200,combo);assertFalse(h.ready(5500,combo,1200))
        h.reset();h.key(108,1,true,0,6000,combo);h.key(109,1,true,0,6100,combo);h.reset();assertFalse(h.ready(7500,combo,1200))
        h.key(108,1,true,0,8000,combo);h.key(109,1,true,0,14000,combo);assertFalse(h.ready(16000,combo,1200))
    }
    @Test fun staleDeviceCannotLockOutAnotherController() {
        val h=HoldChord();h.key(108,1,true,0,100,combo);h.key(108,2,true,0,6000,combo);h.key(109,2,true,0,6100,combo);assertTrue(h.ready(7300,combo,1200))
    }
    @Test fun completedChordGetsItsFullHoldEvenNearTheIncompleteKeyExpiry() {
        val h=HoldChord();h.key(108,1,true,0,100,combo);h.key(109,1,true,0,4500,combo)
        assertEquals(2000L,h.nextCheckDelay(4500,combo,2000))
        assertFalse(h.ready(6499,combo,2000));assertTrue(h.ready(6500,combo,2000))
    }
    @Test fun gameplayButtonsAndRepeatsNeverMoveTheOriginalDeadlineIncludingTimeZero() {
        val h=HoldChord();h.key(96,1,true,0,0,combo)
        h.key(108,1,true,0,0,combo);h.key(109,1,true,0,0,combo)
        assertEquals(1200L,h.nextCheckDelay(0,combo,1200))
        h.key(96,1,false,0,600,combo);h.key(108,1,true,1,600,combo)
        h.key(109,1,true,0,700,combo) // Duplicate DOWN from a driver, not a new hold.
        assertEquals(500L,h.nextCheckDelay(700,combo,1200))
        assertFalse(h.ready(1199,combo,1200));assertTrue(h.ready(1200,combo,1200))
        assertNull(h.nextCheckDelay(1200,combo,1200))
    }
    @Test fun anotherControllerCanCompleteItsOwnChordWhileFirstHasAHeldButton() {
        val h=HoldChord();h.key(108,1,true,0,100,combo)
        h.key(108,2,true,0,200,combo);h.key(109,2,true,0,300,combo)
        h.reset(1);assertEquals(1100L,h.nextCheckDelay(400,combo,1200))
        assertTrue(h.ready(1500,combo,1200))
    }
    @Test fun removalAndComboChangesCancelOnlyRelevantPendingHolds() {
        val h=HoldChord();h.key(108,1,true,0,100,combo);h.key(109,1,true,0,200,combo)
        h.reset(1);assertNull(h.nextCheckDelay(300,combo,1200));assertFalse(h.ready(1500,combo,1200))
        h.key(108,2,true,0,2000,combo);h.key(109,2,true,0,2100,combo)
        assertNull(h.nextCheckDelay(2200,setOf(106,107),1200))
        assertFalse(h.ready(3400,combo,1200))
    }
    @Test fun earliestCompleteControllerDeadlineWinsAndReleaseCancelsIt() {
        val h=HoldChord()
        for(id in 1..2){h.key(108,id,true,0,id*100L,combo);h.key(109,id,true,0,id*100L,combo)}
        assertEquals(1000L,h.nextCheckDelay(300,combo,1200))
        h.key(108,1,false,0,400,combo)
        assertEquals(1000L,h.nextCheckDelay(400,combo,1200))
        assertFalse(h.ready(1399,combo,1200));assertTrue(h.ready(1400,combo,1200))
    }
}
