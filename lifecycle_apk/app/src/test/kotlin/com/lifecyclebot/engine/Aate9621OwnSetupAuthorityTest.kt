package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.Cortex7885
import com.lifecyclebot.engine.cortex.CortexLedger7885
import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.cortex.LaneRealisedGovernor8295
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9621 (R185) — owner, 18 Dec: "we still reject the best trades the bot finds"; "no aggregate data thats a hard chat
 * rule". 13:46 report: MOONSHOT FRESH_DEEP_POOL_8720 n54 +162.7 % and DISTRIBUTED_HOLDERS_8720 n70 +120.2 %, SHITCOIN
 * FRESH_DEEP_POOL_8720 n36 +33.8 % read auth=0.00 (labels 1.00, realisedCap8291) because OTHER setups' live closes in the
 * lane lost. A setup is now governed by its own labels and its own live closes only.
 */
class Aate9621OwnSetupAuthorityTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()

    private fun book(n: Int, mean: Double, sd: Double): CortexLedger7885.Stat {
        val s = CortexLedger7885.realisedStat8187()
        s.n = n.toDouble(); s.sum = mean * n; s.sumSq = (sd * sd + mean * mean) * n
        s.wins = 0.6 * n; s.runners = 0.4 * n
        return s
    }

    @Test fun aProvenSetupKeepsFullAuthorityWhenOnlyOtherSetupsLost() {
        // MOONSHOT FRESH_DEEP_POOL_8720 n54 +162.7 %, run 40 %: the labels as the report shows them.
        val fdp = book(54, 162.7, 300.0)
        assertTrue(LanePlaybook7907.setupProvenPositive7948(fdp))
        // What the wiring now passes: the setup's own closes (none), no lane bank.
        val kept = LaneRealisedGovernor8295.governedCopy8295(fdp, null, null)
        assertEquals(54.0, kept.n, 0.0)
        assertTrue(LanePlaybook7907.setupProvenPositive7948(kept))
        assertEquals(1.0, LanePlaybook7907.setupFraction7955(kept), 0.0)
        assertEquals(1.0, Cortex7885.setupRealisedCap8291(0.0, Double.NaN, 0.0, Double.NaN, 0.0), 0.0)
        // What the 9620 wiring did with the lane's other closes (EXPRESS n14 -8.7 %): proof taken away.
        val before = LaneRealisedGovernor8295.governedCopy8295(fdp, null, doubleArrayOf(14.0, -8.7))
        assertTrue(before.n < 30.0)
        assertFalse(LanePlaybook7907.setupProvenPositive7948(before))
        assertEquals(0.0, Cortex7885.setupRealisedCap8291(0.0, Double.NaN, 14.0, -8.7, 10.0), 0.0)
    }

    @Test fun theSetupsOwnLiveLossesStillGovernIt() {
        val fdp = book(54, 162.7, 300.0)
        val lost = LaneRealisedGovernor8295.governedCopy8295(fdp, doubleArrayOf(2.0, -30.0), null)
        assertTrue(lost.n < fdp.n)
        assertTrue(lost.mean() < fdp.mean())
        assertEquals(0.0, Cortex7885.setupRealisedCap8291(2.0, -20.0, 0.0, Double.NaN, 0.0), 0.0)
        assertFalse(LaneRealisedGovernor8295.tailRefuted8295(null))
    }

    @Test fun wiring() {
        val pb = src("cortex/LanePlaybook7907.kt")
        assertTrue(pb.contains("private fun laneRealised8295(lane: String): DoubleArray? = null"))
        assertTrue(pb.contains("LaneRealisedGovernor8295.governedCopy8295(exec, rr, laneRealised8295(lane))"))
        val cx = src("cortex/Cortex7885.kt")
        assertTrue(cx.contains("return setupRealisedCap8291(s?.getOrNull(0) ?: 0.0, s?.getOrNull(1) ?: Double.NaN, 0.0, Double.NaN, 0.0)"))
        // The lane's record is still measured and shown; it no longer decides another setup's authority.
        assertTrue(cx.contains("realisedByLane8291[lane] = laneRealised8291(gradeBook8144.realisedSeries(lane, null, null, mode))"))
        assertTrue(pb.contains("LaneRealisedGovernor8295.statusLine8295(MENU.keys"))
    }
}
