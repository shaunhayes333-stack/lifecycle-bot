package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.FearGreedAI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9793 (R256) — the market-wide Fear & Greed index scores no coin and is never read on the decision thread. */
class Aate9793NoMarketIndexDecidesTest {
    private val src = File("src/main/kotlin/com/lifecyclebot/v3/scoring/FearGreedAI.kt").readText()

    @Test fun aReadIsDueFiveMinutesAfterTheLastAttemptAnsweredOrNot() {
        assertTrue(FearGreedAI.due9793(0L, 1_000L))
        assertFalse(FearGreedAI.due9793(1_000L, 1_000L + 299_999L))
        assertTrue(FearGreedAI.due9793(1_000L, 1_000L + 300_000L))
        assertTrue("a clock that went back reads again", FearGreedAI.due9793(10_000L, 5_000L))
    }

    @Test fun theScoreReadsNothingAndDecidesNothing() {
        val score = src.substringAfter("override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {")
        assertTrue(score.contains("value = 0,"))
        assertTrue(score.contains("refreshBehind9793()"))
        assertFalse("no read on the caller's thread", score.contains("fetchIndex()"))
        assertFalse("the bot's own past outcomes do not score a coin", score.contains("BehaviorAI.getInternalSentiment()"))
        assertEquals(1, Regex("fetchIndex\\(\\)").findAll(src.substringAfter("private fun refreshBehind9793()").substringBefore("/** Fetch the Fear")).count())
    }
}
