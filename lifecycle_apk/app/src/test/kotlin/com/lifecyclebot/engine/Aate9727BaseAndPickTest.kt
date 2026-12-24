package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.HunterShadow9375
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.RunnerHunter9230
import com.lifecyclebot.engine.truth.StrategyMove8153
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9727 — a base starts a new move; a pick finds a coin and does not excuse it; a falling chart binds on every live buy. */
class Aate9727BaseAndPickTest {
    private val now = 1_800_000_000_000L
    private fun bar(at: Long, low: Double, high: Double) = Candle(at, low, 0.0, 0.0, 0.0, highUsd = high, lowUsd = low)
    private fun minutes(n: Int, low: Double, high: Double) = (0 until n).map { bar(now - it * 60_000L, low, high) }

    @Test fun aQuarterHourOfTradeInsideItsRangeIsABase() {
        assertTrue(StrategyMove8153.basedOnBars9727(minutes(15, 1.0, 1.44), 1.35, now))
        assertFalse("a vertical coin is not based", StrategyMove8153.basedOnBars9727(minutes(15, 1.0, 4.5), 4.4, now))
        assertFalse("three minutes of trade is not a base", StrategyMove8153.basedOnBars9727(minutes(3, 1.0, 1.2), 1.2, now))
        assertFalse("the present price counts: broken far out of the range", StrategyMove8153.basedOnBars9727(minutes(15, 1.0, 1.3), 2.4, now))
        assertFalse(StrategyMove8153.basedOnBars9727(minutes(15, 1.0, 1.2), Double.NaN, now))
    }

    @Test fun manyMarksInOneMinuteAreOneMinuteAndOldMarksAreNone() {
        assertFalse(StrategyMove8153.basedOnBars9727((0 until 40).map { bar(now - it * 1_000L, 1.0, 1.1) }, 1.05, now))
        assertFalse(StrategyMove8153.basedOnBars9727(minutes(15, 1.0, 1.1).map { it.copy(ts = it.ts - 3_600_000L) }, 1.05, now))
    }

    @Test fun aPickEarnsItsWaiversOnItsOwnForwardRecordAndAReplayCellNeverDoes() {
        RunnerHunter9230.resetForTest9230()
        try {
            val t = System.currentTimeMillis()
            val mint = "Hunt9727AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(t, 1.0e-5, 30.0, 1, 120.0))
            assertTrue("still found, seated and dispatched", RunnerHunter9230.liveFire9230(mint, t))
            assertFalse("but no gate is waived for it", RunnerHunter9230.earnedFire9727(mint, t))
            repeat(RunnerHunter9230.MIN_FORWARD_N_9230) { RunnerHunter9230.gradeForTest9230(if (it % 2 == 0) 60.0 else -10.0, 1.0) }
            assertTrue("until its own model proves itself forward", RunnerHunter9230.earnedFire9727(mint, t))
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(t, 1.0e-5, 30.0, 1, 120.0,
                shadow9377 = HunterShadow9375.Proof("W+1/HOLD", 39_688, 11.8, 0.9, 0.3)))
            assertTrue(RunnerHunter9230.liveFire9230(mint, t))
            assertFalse("a replay cell of other launches is not this coin's evidence", RunnerHunter9230.earnedFire9727(mint, t))
        } finally { RunnerHunter9230.resetForTest9230() }
    }

    @Test fun aFallingChartBindsOnAFireToo() {
        assertFalse(LaneAuthority8577.fireAdvisory9025("CANDIDATE_ADMISSION_8136_" + ChartDirection9607.RED_REASON_9607))
        assertTrue(LaneAuthority8577.fireAdvisory9025("CANDIDATE_ADMISSION_8136_" + ChartDirection9607.HIGH_REASON_9607))
    }
}
