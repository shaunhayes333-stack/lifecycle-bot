package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneExitGrade8888
import com.lifecyclebot.engine.truth.LaneExitGrade8888.Diff8888
import com.lifecyclebot.engine.truth.LaneExitGrade8888.Lane8888
import com.lifecyclebot.engine.truth.LaneExitGrade8888.Verdict8888
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9135 wired the lane's pooled exit grade into the live doctrine line; V5.0.9821 (R280) takes it out (owner, 23 Dec: no grading
 * or building on aggregate data). The live trail and hold keep the doctrine's own share whatever the pooled grade says.
 */
class Aate9135LaneKeepWiredTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    @After fun clean() { LaneExitGrade8888.setForTest8888(emptyList()) }

    @Test fun aPooledGradeMovesNoLiveLine() {
        // 1 Dec 02:30's pooled grade said SHITCOIN keep-70 % BETTER; it is measured and decides nothing
        LaneExitGrade8888.setForTest8888(listOf(
            Lane8888("SHITCOIN", 623, 127, 2.2, -15.5, -8.5, listOf(
                Diff8888(0.70, 623, 15, 1.5, 0.6, Verdict8888.BETTER)))))
        // a SHITCOIN position that peaked 3x and sits at 1.8x: above the doctrine's 45 % give-back line (1.65x) it rides
        assertFalse(RunnerDoctrine8584.trailBreached8630("SHITCOIN", 80.0, 200.0, 10.0))
        assertTrue("and sells under it", RunnerDoctrine8584.trailBreached8630("SHITCOIN", 60.0, 200.0, 10.0))
    }

    @Test fun noLiveSiteReadsThePool() {
        val d = src("engine/RunnerDoctrine8584.kt")
        assertFalse(d.contains("liveKeep9135"))
        assertFalse(d.contains("LaneExitGrade8888.provenKeep8888"))
        assertTrue(d.contains("else trailBreached8630(lane, pnlPct, peak, armPct = armPct) && trailBreached8630(lane, prev, peak, armPct = armPct)"))
        assertFalse(src("engine/Executor.kt").contains("liveKeep9135"))
    }
}
