package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneExitGrade8888
import com.lifecyclebot.engine.truth.LaneExitGrade8888.Diff8888
import com.lifecyclebot.engine.truth.LaneExitGrade8888.Lane8888
import com.lifecyclebot.engine.truth.LaneExitGrade8888.Verdict8888
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9135 — the live doctrine trail and hold keep the share the lane's own exit grade proved. */
class Aate9135LaneKeepWiredTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    @After fun clean() { LaneExitGrade8888.setForTest8888(emptyList()) }

    @Test fun aProvenShareReachesTheLiveLine() {
        // superseded by V5.0.9669 — before the grade has run since start the live default is the share it proved on 1,861 decisions
        assertEquals("no grade yet: the live default", RunnerDoctrine8584.DEFAULT_LIVE_KEEP_9669, RunnerDoctrine8584.liveKeep9135("SHITCOIN"), 0.0)
        // 1 Dec 02:30: SHITCOIN keep-70 % BETTER +1.5 +- 0.6; MOONSHOT SAME
        LaneExitGrade8888.setForTest8888(listOf(
            Lane8888("SHITCOIN", 623, 127, 2.2, -15.5, -8.5, listOf(
                Diff8888(0.70, 623, 15, 1.5, 0.6, Verdict8888.BETTER), Diff8888(0.40, 623, 6, -0.9, 0.7, Verdict8888.SAME))),
            Lane8888("MOONSHOT", 636, 234, 5.1, -13.2, -5.4, listOf(
                Diff8888(0.70, 636, 16, 0.7, 0.8, Verdict8888.SAME)))))
        assertEquals(0.70, RunnerDoctrine8584.liveKeep9135("SHITCOIN"), 0.0)
        assertEquals("a SAME grade keeps the doctrine's", RunnerDoctrine8584.KEEP_8584, RunnerDoctrine8584.liveKeep9135("MOONSHOT"), 0.0)
        // a SHITCOIN position that peaked 3x and sits at 1.8x: under the 45 % give-back line (1.65x) it holds, under keep 70 % (2.1x) it sells
        assertFalse(RunnerDoctrine8584.trailBreached8630("SHITCOIN", 80.0, 200.0, 10.0, keep = RunnerDoctrine8584.KEEP_8584))
        assertTrue(RunnerDoctrine8584.trailBreached8630("SHITCOIN", 80.0, 200.0, 10.0, keep = RunnerDoctrine8584.liveKeep9135("SHITCOIN")))
    }

    @Test fun onlyTheLiveSitesPassIt() {
        val d = src("engine/RunnerDoctrine8584.kt")
        assertTrue(d.contains("trailBreached8630(lane, pnlPct, peak, armPct = armPct, keep = liveKeep9135(lane))"))
        assertTrue(src("engine/Executor.kt").contains("keep = RunnerDoctrine8584.liveKeep9135(lane8630)) &&   // V5.0.9135"))
        assertTrue("the grade's own baseline stays the doctrine's", d.contains("keep: Double = KEEP_8584): Boolean {        // V5.0.9135"))
    }
}
