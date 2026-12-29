package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneExitGrade8888
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9169 — the sliding profit lock is graded per lane against the doctrine for diagnostics only since 9880. */
class Aate9169SlidingLockGradeTest {
    @After fun clean() { LaneExitGrade8888.setForTest8888(emptyList()) }

    private fun rows(lane: String, n: Int, slideOver: Double) = List(n) { i ->
        val noise = if (i % 2 == 0) 0.5 else -0.5
        LaneExitGrade8888.Graded8888(lane, true, doubleArrayOf(10.0, 10.0, 10.0), 10.0 + slideOver + noise)
    }

    @Test fun aLaneWhoseSlidingLockBanksMoreIsStillReported() {
        val g = LaneExitGrade8888.grade8888(rows("CORE", 150, 6.0) + rows("MOONSHOT", 150, -6.0))
        LaneExitGrade8888.setForTest8888(g)
        assertTrue(LaneExitGrade8888.provenSliding9169("CORE"))
        assertFalse("the runner lane keeps the doctrine", LaneExitGrade8888.provenSliding9169("MOONSHOT"))
        assertEquals("a sliding verdict is not a kept share", null, LaneExitGrade8888.provenKeep8888("CORE"))
        assertTrue(LaneExitGrade8888.statusLine8888().contains("slide=+6.0"))
    }

    @Test fun theSlidingReplayLocksAWinnerAndStopsALoser() {
        // V5.0.9173 — +40 % then a gentle fade: the lock (the fluid floor, held to the runner trail on a promoted runner lane)
        // breaches and confirms on the next mark, so the replay banks a profit where holding to the end banks the cost.
        // (9169 ended the fade with a gap to 1.0 on the confirming mark, which fills at that mark — a test-path error.)
        val up = doubleArrayOf(1.0, 1.10, 1.40, 1.37, 1.34, 1.31, 1.28, 1.25, 1.22, 1.19, 1.16, 1.13, 1.0)
        val t = LongArray(up.size) { it * 30_000L }
        val net = LaneExitGrade8888.slidingNet9169(t, up, 0, 1.0, "CORE", 10.0, 3_600_000L, 3.0, 0L)!!
        assertTrue("locked a profit above the fade: $net", net > 3.0)
        val down = DoubleArray(up.size) { if (it == 0) 1.0 else maxOf(0.80, 1.0 - 0.05 * it) }
        assertTrue(LaneExitGrade8888.slidingNet9169(t, down, 0, 1.0, "CORE", 10.0, 3_600_000L, 3.0, 0L)!! < -10.0)
    }

    @Test fun aWinningSlidingGradeCannotTakeTheRunnerOrRaiseItsLock() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/RunnerDoctrine8584.kt").readText()
        assertTrue(src.contains("fun profitTakingOwned8630(lane: String?): Boolean = rides8584(lane)"))
        assertFalse(src.contains("LaneExitGrade8888.provenSliding9169"))
        val lane = "MOONSHOT"
        val before = RunnerTrail8419.tickLockLevel8419(lane, 40.0, 32.0)
        assertTrue(before < 32.0)
        LaneExitGrade8888.setForTest8888(LaneExitGrade8888.grade8888(rows(lane, 150, 6.0)))
        assertTrue(LaneExitGrade8888.provenSliding9169(lane))
        assertTrue(RunnerDoctrine8584.profitTakingOwned8630(lane))
        assertEquals(before, RunnerTrail8419.tickLockLevel8419(lane, 40.0, 32.0), 0.0)
        assertFalse(RunnerDoctrine8584.profitTakingOwned8630("QUALITY"))
    }
}
