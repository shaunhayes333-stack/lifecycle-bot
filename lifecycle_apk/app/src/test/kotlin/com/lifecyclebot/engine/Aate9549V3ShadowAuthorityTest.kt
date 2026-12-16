package com.lifecyclebot.engine

import com.lifecyclebot.v3.decision.ConfidenceEngine
import com.lifecyclebot.v3.decision.OpsMetrics
import com.lifecyclebot.v3.learning.LearningMetrics
import com.lifecyclebot.v3.scoring.ScoreCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9549V3ShadowAuthorityTest {
    @Test fun changingOnlyPaperShadowCountersCannotMoveCandidateConfidence() {
        val engine = ConfidenceEngine()
        val card = ScoreCard(emptyList())
        val ops = OpsMetrics()
        val metrics = LearningMetrics(classifiedTrades = 120, last20WinRatePct = 50.0)
        val baseline = engine.compute(card, metrics, ops)
        for (rate in listOf(1.0, 25.0, 50.0, 100.0)) {
            assertEquals(baseline, engine.compute(card, metrics.copy(missedWinnerRatePct = rate), ops))
            assertEquals(baseline, engine.compute(card, metrics.copy(falseBlockRatePct = rate), ops))
        }
        assertTrue(engine.compute(card, metrics.copy(last20WinRatePct = 75.0), ops).statistical > baseline.statistical)
        assertTrue(engine.compute(card, metrics, ops.copy(walletHealthy = false)).effective < baseline.effective)
    }
}
