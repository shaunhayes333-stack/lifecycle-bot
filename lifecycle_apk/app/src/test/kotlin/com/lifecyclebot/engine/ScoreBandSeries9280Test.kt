package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreBandSeries9280Test {
    @Test fun aCloseCanAppearUnderTwoScoresWithoutPoolingEitherSeries() {
        val before = ScoreExpectancyTracker.exportState()
        try {
            ScoreExpectancyTracker.reset()
            ScoreExpectancyTracker.importState(mapOf(
                "LIVE|CORE:4" to listOf(77.6),
                "LIVE|NATIVE8528_CORE:4" to listOf(77.6),
                "LIVE|CORE:10" to listOf(10_000.0),
                "PAPER|CORE:4" to listOf(-8.0),
            ))
            val core = ScoreExpectancyTracker.scoreBands("CORE")
            assertEquals(listOf(40, 100, 40), core.map { it.low })
            assertEquals(listOf("LIVE|CORE", "LIVE|CORE", "PAPER|CORE"), core.map { it.series })
            assertEquals(100, core[1].high)
            assertEquals(10_000.0, core[1].mean, 0.0)
            assertEquals(1, ScoreExpectancyTracker.scoreBands("NATIVE8528_CORE").single().samples)
            LearningEnvironment7835.withMode("LIVE", canonical = true) {
                assertEquals(2, requireNotNull(ScoreExpectancyTracker.laneStats7380("CORE")).first)
            }
            assertTrue(ScoreExpectancyTracker.snapshot("CORE").contains("LIVE|CORE[100-100]n=1"))
        } finally {
            ScoreExpectancyTracker.reset()
            ScoreExpectancyTracker.importState(before)
        }
    }
}
