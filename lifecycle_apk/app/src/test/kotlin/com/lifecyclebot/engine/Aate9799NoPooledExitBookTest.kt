package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9799 (R261) — no pooled exit book (operator take level, lane underwater book, layer mean, lane scratch streak) decides a coin. */
class Aate9799NoPooledExitBookTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theNumbersAreTheCoinsOwn() {
        assertEquals(RunnerBank9499.ARM, RunnerBank9499.climbTake9786("MOONSHOT"), 0.0)
        assertEquals(45L * 60_000L, com.lifecyclebot.engine.truth.TradePlan7739.underwaterMsFor7877("SHITCOIN"))
        assertEquals(-1.5, ChopFilter.earlyDeathCutoffPct("MOONSHOT"), 0.0)
    }

    @Test fun noCallerIsLeft() {
        assertFalse(src("engine/RunnerBank9499.kt").contains("operatorTakeFor9648(lane)"))
        assertFalse(src("engine/truth/TradePlan7739.kt").contains("ExitRegret7752.underwaterHoldMs("))
        assertFalse(src("engine/ChopFilter.kt").contains("HoldDurationTracker.bucketMean("))
        val sc = src("v3/scoring/ShitCoinTraderAI.kt")
        assertFalse(sc.contains("ScratchStreakRegistry.streakFor(")); assertTrue(sc.contains("val scratchMult4160 = 1.0"))
        assertTrue(File("../ci/no_average_decides_9787.py").readText().contains("NO_CALLER = ("))
    }
}
