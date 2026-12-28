package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.FluidLearningAI as F
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9790 (R254) — no closed-trade count, pooled win rate or outcome streak moves a bootstrap-to-mature threshold. */
class Aate9790NoCountMovesAThresholdTest {
    private val src = File("src/main/kotlin/com/lifecyclebot/v3/scoring/FluidLearningAI.kt").readText()

    @Test fun onlyTheOwnersDialMovesTheProgress() {
        assertEquals(0.0, F.NO_AVERAGE_PROGRESS_9790, 0.0)
        assertEquals(0.0, F.dialProgress9790(0.0), 0.0)
        assertEquals("defensive dial tightens 15 %", 0.15, F.dialProgress9790(-0.5), 1e-12)
        assertEquals("aggressive dial cannot go below bootstrap", 0.0, F.dialProgress9790(0.5), 0.0)
        assertEquals(25.0, F.BOOTSTRAP_CONFIDENCE_BOOST_9790, 0.0)
    }

    @Test fun theProgressReadsNoCountNoRateNoStreak() {
        val progress = src.substringAfter("fun getLearningProgress(): Double").substringBefore("\n")
        assertEquals(" = NO_AVERAGE_PROGRESS_9790", progress)
        for (gone in listOf("blendedWinRate", "earnedCeiling", "progressReadA08", "behaviorEffect", "rawConfidence * behaviorModifier",
                "rawTotalTrades >= BOOTSTRAP_PHASE_END", "totalTrades >= EARLY_BOOTSTRAP_TRADES) return false",
                "(tradeCount * 0.5).coerceAtMost(25.0)", "marketsCachedProgress", "altsCachedProgress"))
            assertFalse(gone, src.contains(gone))
        assertTrue(src.contains("fun getMarketsLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790"))
        assertTrue(src.contains("fun getAltsLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790"))
    }

    @Test fun theRatchetHoldsTheSource() {
        val ratchet = File("../ci/no_average_decides_9787.py").readText()
        assertTrue(ratchet.contains("fun getLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790"))
        assertFalse(ratchet.contains("\"learning_progress\":"))
    }
}
