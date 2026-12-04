package org.retros.console

import org.junit.Assert.*
import org.junit.Test
import org.retros.console.theme.BackgroundFrameClock

class BackgroundFrameClockTest {
    @Test fun thirtyFpsDoesNotDropToTwentyOneOnA64HzDisplay() {
        val clock=BackgroundFrameClock(1_000_000_000L/30)
        val frames=(0..640).mapNotNull {clock.step(it*1_000_000_000L/64)}
        assertEquals(300,frames.size)
        assertEquals(10f,frames.sum(),.02f)
    }
    @Test fun resumedClockSkipsMissedFramesAndBoundsMotion() {
        val clock=BackgroundFrameClock(1_000_000_000L/15)
        assertNull(clock.step(0))
        assertEquals(.1f,clock.step(5_000_000_000L)!!,0f)
        assertNull(clock.step(5_000_000_001L))
        assertNotNull(clock.step(5_070_000_000L))
    }
}
