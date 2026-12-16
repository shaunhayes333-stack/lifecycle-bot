package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LearntBars9515
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9515 — the curve exit bar follows the stake; Moonshot's learnt score floor binds. */
class Aate9515LearntBarsTest {

    @Test fun theCurveBarFollowsTheStake() {
        val wall = 0.000756 / 0.05
        assertEquals(0.2, LearntBars9515.curveBar9515(0.05, wall), 1e-9)          // 0.05 SOL stake: 0.2 real SOL
        assertEquals(4.0 * wall, LearntBars9515.curveBar9515(0.001, wall), 1e-9)  // never below the fixed-cost wall
        assertEquals(0.5, LearntBars9515.curveBar9515(Double.NaN, wall), 1e-9)  // no live stake yet: the bar as before
        assertEquals(2.0, LearntBars9515.curveBar9515(0.5, wall), 1e-9)           // a bigger stake raises it above 0.5
        assertEquals(LearntBars9515.OLD_CURVE_BAR_9515, LearntBars9515.curveBar9515(Double.NaN, Double.NaN), 1e-9)
    }

    @Test fun theLearntScoreFloorBinds() {
        // 14 Dec reports: learnt 32, nudged to 38; 6LfDEx 36 and 2uiRvp 35 were refused
        assertEquals(32, LearntBars9515.scoreBar9515(32, 6))
        assertTrue(36 >= LearntBars9515.scoreBar9515(32, 6))
        assertTrue(35 >= LearntBars9515.scoreBar9515(32, 6))
        // a winning lane's nudge may still lower it
        assertEquals(27, LearntBars9515.scoreBar9515(32, -5))
        assertEquals(0, LearntBars9515.scoreBar9515(2, -5))
    }

    @Test fun theBarsAreWired() {
        fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()
        assertTrue(src("engine/LaneAgeLiquidityTruth8140.kt").contains("LearntBars9515.curveOk9515(real,"))
        assertEquals(2, Regex("LearntBars9515\\.curveOk9515\\(real,").findAll(src("engine/LiquidityOwnership8522.kt")).count())
        assertTrue(src("engine/RunnerGrabLane8343.kt").contains("real >= com.lifecyclebot.engine.truth.LearntBars9515.curveBarNow9515()"))
        assertTrue(src("v3/scoring/MoonshotTraderAI.kt").contains("LearntBars9515.scoreBar9515(maxOf(minScore, wrFloor), personalityFloorBias + moonshotAdaptiveBias)"))
        assertTrue(src("engine/WalletSpend9514.kt").contains("lastStakeSol = sizeSol"))
        assertTrue(src("engine/TradePath9074.kt").contains("LearntBars9515.line9515()"))
    }
}
