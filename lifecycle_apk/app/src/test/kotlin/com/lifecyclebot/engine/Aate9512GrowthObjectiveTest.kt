package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.GrowthObjective9512
import com.lifecyclebot.engine.truth.GrowthObjective9512.Close9512
import com.lifecyclebot.engine.truth.RefusedPath9512
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 14 Dec 20:49 Brisbane (5.0.9510): "all kept" closes printed a +31.9 % mean return while the balance lost 5.05 SOL, and no
 * report held a refused coin's price after its refusal. R135 scores every brain on the balance's log-growth per trade at
 * a $25 balance's stake fraction; RefusedPath9512 records each refused coin's 1/5/15/60-minute move and peak.
 */
class Aate9512GrowthObjectiveTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()

    @Test fun positiveMeanReturnCanShrinkTheBalance() {
        // One +300 % and four -60 %: mean +12 %, yet at half the balance per trade the balance shrinks.
        val closes = listOf(300.0, -60.0, -60.0, -60.0, -60.0).mapIndexed { i, p -> Close9512(i.toLong(), Double.NaN, p) }
        assertTrue(closes.map { it.pct }.average() > 0.0)
        val g = GrowthObjective9512.atFraction9512(closes, 0.5)
        assertTrue(g.meanLog < 0.0)
        assertTrue(g.perDoubling.isInfinite())
    }

    @Test fun doublingCountsFollowLogGrowth() {
        val x = GrowthObjective9512.Growth9512(10, kotlin.math.ln(2.0) / 100.0, 0.0)
        assertEquals(100.0, x.perDoubling, 1e-9)
        // $25 to $1,000,000 is ln(40,000)/ln(2) = 15.29 doublings.
        assertEquals(1528.8, x.toGoal, 0.1)
    }

    @Test fun balancePathWalksBackFromTheEquityNow() {
        // 1.0 -> 1.1 -> 0.99: +10 % then -10 % of the balance each time.
        val g = GrowthObjective9512.observed9512(listOf(Close9512(1L, 0.1, 50.0), Close9512(2L, -0.11, -50.0)), 0.99)
        assertEquals(2, g.n)
        assertEquals((kotlin.math.ln(1.1) + kotlin.math.ln(0.9)) / 2.0, g.meanLog, 1e-9)
    }

    @Test fun stakeFractionAt25ComesFromTheMeasuredStake() {
        // 0.0515 SOL route-minimum ticket at $57.27 is 11.8 % of a $25 balance (14 Dec replay).
        val stake = GrowthObjective9512.medianStake9512(listOf(Close9512(1L, -0.00515, -10.0), Close9512(2L, 0.0103, 20.0), Close9512(3L, 0.0, 0.1)))
        assertEquals(0.0515, stake, 1e-9)
        assertEquals(0.118, GrowthObjective9512.fractionAt25_9512(stake, 57.27), 0.001)
        assertTrue(GrowthObjective9512.fractionAt25_9512(Double.NaN, 57.27).isNaN())
    }

    @Test fun doorGrowthRequiresIndividualReturnsInsteadOfATaylorApproximation() {
        // V9528: moment sums cannot recover exact log growth. The actual individual losing coins still shrink it.
        assertTrue(GrowthObjective9512.doorGrowth9512(10.0, -133.0, 10 * 13.3 * 13.3, 0.118).isNaN())
        val closes = (1L..10L).map { Close9512(it, Double.NaN, -13.3) }
        val g = GrowthObjective9512.atFraction9512(closes, .118)
        assertTrue(g.meanLog < 0.0)
        assertEquals(kotlin.math.ln1p(.118 * -.133), g.meanLog, 1e-12)
    }

    @Test fun refusedPathFillsEachCheckpointOnce() {
        assertEquals(0, RefusedPath9512.slot9512(60_000L) { false })
        assertEquals(-1, RefusedPath9512.slot9512(59_999L) { false })
        assertEquals(1, RefusedPath9512.slot9512(5L * 60_000L + 1_000L) { it == 0 })
        assertEquals(-1, RefusedPath9512.slot9512(5L * 60_000L + RefusedPath9512.CHECKPOINT_GRACE_MS_9512 + 1L) { false })
        assertEquals(3, RefusedPath9512.slot9512(60L * 60_000L) { false })
    }

    @Test fun refusedPathReportsByReason() {
        RefusedPath9512.clear9512()
        val t0 = 1797245339238L
        RefusedPath9512.note9512("RunMint111111111111111111111111111pump", "EXPRESS", "EXEC_ECONOMICS", t0, t0 + 60_000L, 12.0)
        RefusedPath9512.note9512("RunMint111111111111111111111111111pump", "EXPRESS", "EXEC_ECONOMICS", t0, t0 + 5L * 60_000L, 150.0)
        RefusedPath9512.note9512("RunMint111111111111111111111111111pump", "EXPRESS", "EXEC_ECONOMICS", t0, t0 + 61L * 60_000L, 40.0)
        val r = RefusedPath9512.report9512(t0 + 62L * 60_000L)
        assertTrue(r, r.contains("coins=1 hourDone=1 ran100+=1"))
        assertTrue(r, r.contains("EXEC_ECONOMICS n1 mean@1/5/15/60m=+12/+150/?/+40 peak=+150 ran100+=1"))
        assertTrue(r, r.contains("1/5/15/60m=+12/+150/?/+40 peak=+150 at+5m"))
        RefusedPath9512.clear9512()
    }

    @Test fun reportAndLabelerCarryTheNewLines() {
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("if (!o.admitted) try { RefusedPath9512.note9512("))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("Refused coin paths (§9512)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("Door growth (§9512)"))
        assertTrue(src("engine/truth/EconomicScorecard9037.kt").contains("money9512 7 days"))
        assertTrue(src("engine/truth/LaunchFacts8840.kt").contains("unseen9340(\"NO_CREATE_HEARD_9348\"); reAsk9512(mint); return null"))
        assertFalse(src("engine/truth/GrowthObjective9512.kt").contains("SmartSizer"))
    }
}
