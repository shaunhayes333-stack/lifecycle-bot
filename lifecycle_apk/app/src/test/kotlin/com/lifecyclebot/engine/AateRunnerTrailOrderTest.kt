package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AateRunnerTrailOrderTest {
    @Test fun aLateHighCannotEraseTheFirstHunterBreach() {
        val key = "hunter-delay-" + System.nanoTime()
        fun mark(t: Long, pct: Double) = RunnerHunter9230.trailDue9230(key, pct, 51.4, t)
        assertFalse(mark(1_000, 47.0))
        assertFalse(mark(26_618, 19.5))
        assertFalse(mark(1_000, 47.0))
        assertTrue(mark(28_450, 17.2))
    }

    @Test fun oldHunterBreachesCannotReplayAfterRecovery() {
        val key = "hunter-recovery-" + System.nanoTime()
        fun mark(t: Long, pct: Double) = RunnerHunter9230.trailDue9230(key, pct, 60.0, t)
        assertFalse(mark(1_000, 30.0))
        assertFalse(mark(2_000, 55.0))
        assertFalse(mark(1_000, 30.0))
        assertFalse(mark(3_000, 32.0))
        assertFalse(mark(3_000, 32.0))
        assertFalse(mark(33_001, 31.0))
        assertTrue(mark(63_001, 30.0))
    }

    @Test fun doctrineAndLaunchTrailsKeepTheFirstBreachAndIgnoreReplays() {
        for (launch in listOf(false, true)) {
            val key = "trail-delay-$launch-" + System.nanoTime()
            fun mark(t: Long, pct: Double) = RunnerDoctrine8584.trailDue8759(
                key, "SHITCOIN", pct, 110.0, t, launchEdge9278 = launch)
            assertFalse(mark(1_000, 100.0))
            assertFalse(mark(2_000, 110.0))
            assertFalse(mark(3_000, 3.0))
            assertFalse(mark(2_000, 110.0))
            assertTrue(mark(4_000, 2.0))
            assertFalse(mark(3_000, 3.0))
            assertFalse(mark(4_000, 2.0))
        }
    }

    @Test fun aDelayedLowCannotUndoADoctrineRecovery() {
        val key = "trail-recovery-" + System.nanoTime()
        fun mark(t: Long, pct: Double) = RunnerDoctrine8584.trailDue8759(key, "EXPRESS", pct, 62.0, t)
        assertFalse(mark(1_000, 60.0))
        assertFalse(mark(2_000, 62.0))
        assertFalse(mark(3_000, 3.0))
        assertFalse(mark(4_000, 55.0))
        assertFalse(mark(3_000, 3.0))
        assertFalse(mark(5_000, 2.0))
        assertFalse(mark(35_001, 2.0))
        assertTrue(mark(65_001, 2.0))
    }
}
