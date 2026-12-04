package org.retros.console

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.retros.console.display.ControllerFocusPolicy

/** Pure timing/state tests: these do not claim that accessibility metadata proves global focus. */
class ControllerFocusPolicyTest {
    private fun episode(lost: Long = 10_000, home: Long = lost + 100) =
        ControllerFocusPolicy().also { it.lost(lost); it.home(home) }

    @Test fun focusLossWithoutFreshHomeCannotReclaimTheTask() {
        val policy = ControllerFocusPolicy()
        assertFalse(policy.attempt(10_000, true))
        policy.lost(10_000)
        assertFalse(policy.attempt(10_650, true))
    }

    @Test fun homeBeforeFocusLossOrFromAnOlderEpisodeDoesNotAuthorizeRecovery() {
        val policy = ControllerFocusPolicy()
        policy.home(9_900)
        policy.lost(10_000)
        assertFalse(policy.attempt(10_550, true))
        policy.home(9_999)
        assertFalse(policy.attempt(10_650, true))
        policy.home(10_100)
        assertTrue(policy.attempt(10_750, true))
    }

    @Test fun delayedAttemptRequiresSettledButNotStaleHomeEvidence() {
        val before = episode()
        assertFalse(before.attempt(10_599, true))
        assertTrue(before.attempt(10_600, true))

        assertTrue(episode().attempt(11_600, true))
        assertFalse(episode().attempt(11_601, true))
    }

    @Test fun lateHomeAndRepeatedLossCannotExtendTheOriginalEpisode() {
        val boundary = episode(home = 12_500)
        assertTrue(boundary.attempt(13_150, true))

        val expired = ControllerFocusPolicy()
        expired.lost(10_000)
        expired.lost(12_000) // Repeated false focus callbacks are the same episode.
        expired.home(12_501)
        assertFalse(expired.attempt(13_151, true))
    }

    @Test fun lateHandlerExecutionCannotActOnExpiredEvidence() {
        val policy = episode(home = 12_500)
        assertFalse(policy.attempt(14_001, true))
        policy.home(14_002)
        assertFalse(policy.attempt(14_652, true))
    }

    @Test fun oneEpisodeCanAttemptOnlyOnceEvenIfMoreHomeEventsArrive() {
        val policy = episode()
        assertTrue(policy.attempt(10_750, true))
        assertFalse(policy.attempt(10_751, true))
        policy.home(10_800)
        assertFalse(policy.attempt(11_450, true))
        policy.lost(16_000)
        policy.home(16_100)
        assertFalse(policy.attempt(16_750, true))
    }

    @Test fun cancellationRevokesQueuedAndSubsequentHomeUntilOwnedFocusReturns() {
        val policy = episode()
        policy.cancel() // A modal, system window, runtime launch, lock or detach invalidates it.
        assertFalse(policy.attempt(10_750, true))
        policy.home(10_800)
        policy.lost(10_900)
        assertFalse(policy.attempt(11_450, true))

        policy.focused()
        policy.lost(12_000)
        policy.home(12_100)
        assertTrue(policy.attempt(12_750, true))
    }

    @Test fun deliberateLeaveBeforeLossCannotBeRearmedByHome() {
        val policy = ControllerFocusPolicy()
        policy.cancel() // onUserLeaveHint can precede the focus-loss callback.
        policy.lost(10_000)
        policy.home(10_100)
        assertFalse(policy.attempt(10_750, true))
    }

    @Test fun unsafeFinalRecheckCancelsRatherThanWaitingToBecomeSafeAgain() {
        val policy = episode()
        assertFalse(policy.attempt(10_750, false))
        assertFalse(policy.attempt(10_751, true))
        policy.home(10_800)
        assertFalse(policy.attempt(11_450, true))
    }

    @Test fun ownedFocusReturningInvalidatesTheOldCallbackAndOldHome() {
        val policy = episode()
        policy.focused()
        assertFalse(policy.attempt(10_750, true))
        policy.lost(11_000)
        assertFalse(policy.attempt(11_650, true))
        policy.home(11_100)
        assertTrue(policy.attempt(11_750, true))
    }

    @Test fun cooldownSurvivesFocusReturnAndBlocksRapidRepeatedRecovery() {
        val policy = episode()
        assertTrue(policy.attempt(10_750, true))
        policy.focused()
        policy.lost(15_000)
        policy.home(15_100)
        assertFalse(policy.attempt(15_749, true))
        // A blocked episode cannot repeatedly retry at the cooldown boundary.
        assertFalse(policy.attempt(15_750, true))
    }

    @Test fun newLossMayRecoverAtTheCooldownBoundary() {
        val policy = episode()
        assertTrue(policy.attempt(10_750, true))
        policy.focused()
        policy.lost(15_000)
        policy.home(15_100)
        assertTrue(policy.attempt(15_750, true))
    }
}
