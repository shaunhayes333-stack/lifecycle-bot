package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneExitGrade8888
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9169 — the sliding profit lock is graded per lane against the doctrine and runs live where its record proves it. */
class Aate9169SlidingLockGradeTest {
    @After fun clean() { LaneExitGrade8888.setForTest8888(emptyList()) }

    private fun rows(lane: String, n: Int, slideOver: Double) = List(n) { i ->
        val noise = if (i % 2 == 0) 0.5 else -0.5
        LaneExitGrade8888.Graded8888(lane, true, doubleArrayOf(10.0, 10.0, 10.0), 10.0 + slideOver + noise)
    }

    @Test fun aLaneWhoseSlidingLockBanksMoreLeavesTheDoctrineAndRunsTheLock() {
        val g = LaneExitGrade8888.grade8888(rows("CORE", 150, 6.0) + rows("MOONSHOT", 150, -6.0))
        LaneExitGrade8888.setForTest8888(g)
        assertTrue(LaneExitGrade8888.provenSliding9169("CORE"))
        assertFalse("the runner lane keeps the doctrine", LaneExitGrade8888.provenSliding9169("MOONSHOT"))
        assertEquals("a sliding verdict is not a kept share", null, LaneExitGrade8888.provenKeep8888("CORE"))
        assertTrue(LaneExitGrade8888.statusLine8888().contains("slide=+6.0"))
    }

    @Test fun theSlidingReplayLocksAWinnerAndStopsALoser() {
        val up = doubleArrayOf(1.0, 1.10, 1.40, 1.37, 1.34, 1.31, 1.28, 1.25, 1.22, 1.19, 1.0)   // +40 % then fades
        val t = LongArray(up.size) { it * 30_000L }
        val net = LaneExitGrade8888.slidingNet9169(t, up, 0, 1.0, "CORE", 10.0, 3_600_000L, 3.0, 0L)!!
        assertTrue("locked well above the fade: $net", net > 12.0)
        val down = doubleArrayOf(1.0, 0.95, 0.88, 0.85, 0.80, 0.80, 0.80, 0.80, 0.80, 0.80, 0.80)
        assertTrue(LaneExitGrade8888.slidingNet9169(t, down, 0, 1.0, "CORE", 10.0, 3_600_000L, 3.0, 0L)!! < -10.0)
    }

    @Test fun theDoctrineYieldsProfitTakingWhereTheLockIsProven() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/RunnerDoctrine8584.kt").readText()
        assertTrue(src.contains("fun profitTakingOwned8630(lane: String?): Boolean = rides8584(lane) &&"))
        assertTrue(src.contains("LaneExitGrade8888.provenSliding9169(lane?.let { foldLane8630(it) })"))
    }
}
