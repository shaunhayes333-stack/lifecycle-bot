package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SurvivorFollow9582 as Follow
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9751FollowWaveTest {
    private val t = 1_800_000_000_000L
    private val mint = "Follow9751"
    private fun mark(p: Double, dt: Long, now: Long = dt, venue: String = "pump.curve") =
        Follow.onMark(mint, p, t + dt, t + now, venue)
    private fun step(dt: Long) = Follow.earlyStepFor9589(mint, t + dt)
    private fun restart(dt: Long) {
        val snapshot = Follow.encode()
        Follow.resetForTest()
        Follow.restore(snapshot, t + dt)
    }

    @Before fun ready() {
        Follow.resetForTest()
        Follow.onPublished(mint, "READY", t)
        assertFalse(mark(1.0, 1L))
        assertTrue(mark(1.40, 5000L))
        assertEquals(1.4, step(5000L), 0.0)
    }

    @After fun clean() { Follow.resetForTest() }

    @Test fun collapseCannotLendEvidenceToTheNextBounce() {
        assertFalse(mark(1.32, 5100L))
        assertEquals(1.4, step(5200L), 0.0)
        assertFalse(mark(1.18, 5600L))
        assertTrue(step(5600L).isNaN())
        assertFalse(mark(1.40, 5800L))
        assertTrue(step(5800L).isNaN())
        assertTrue(mark(1.80, 70_000L))
        assertEquals(1.80 / 1.40, step(70_001L), 1e-9)
    }

    @Test fun aReviewStillInsideTheMinuteCannotReuseThePriorAnswer() {
        Follow.noteAdmission(mint, "EXPRESS", false, "SAFETY", t + 5001L)
        assertTrue(Follow.section().contains("REFUSE:SAFETY@EXPRESS"))
        assertTrue(mark(2.1, 5200L))
        assertTrue(step(5200L).isNaN())
        assertTrue(Follow.section().contains("firstVerdictAfterReLook=NONE_RECORDED"))
        Follow.noteAdmission(mint, "CORE", true, "OK", t + 5201L)
        assertTrue(Follow.section().contains("firstVerdictAfterReLook=ADMIT@CORE"))
    }

    @Test fun anUnrelatedPrintIsIgnoredAndAUnitJumpWithdrawsTheStep() {
        assertFalse(mark(0.55, 5100L, venue = "other"))
        assertEquals(1.4, step(5200L), 0.0)
        assertFalse(mark(30.0, 5300L))
        assertTrue(step(5300L).isNaN())
    }

    @Test fun aDelayedSweepDoesNotRenewAFullMinute() {
        assertTrue(mark(1.80, 70_000L, 120_000L))
        assertTrue(step(129_999L).isFinite())
        assertTrue(step(130_001L).isNaN())
    }

    @Test fun restartPreservesIndependentBasesAndBothCooldowns() {
        restart(5500L)
        assertTrue(step(5500L).isNaN())
        assertFalse(mark(1.8, 6000L))
        assertFalse(mark(1.5, 70_000L))
        assertTrue(mark(2.1, 71_000L))
        restart(72_000L)
        assertFalse(mark(4.4, 75_000L))
        assertTrue(mark(4.4, 135_000L))
    }
}
