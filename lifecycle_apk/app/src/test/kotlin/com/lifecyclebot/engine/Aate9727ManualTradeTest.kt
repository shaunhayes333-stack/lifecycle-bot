package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.ManualTrade9727
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9727 (repair order P1-10) — the owner's own buy or sale is settled and counted, and is no lesson about the bot. */
class Aate9727ManualTradeTest {
    private fun env(id: String, exit: String, source: String) = CanonicalFinalizedTradeBus6464.Envelope(
        tradeId = id, atMs = System.currentTimeMillis(), realizedPnlSol = 0.02, realizedReturnPct = 80.0, mint = "mint$id",
        lane = "MOONSHOT", positionId = id, mode = "live", proofState = "LIVE_FINALIZED", entrySource = source, exitReason = exit)

    private fun published(e: CanonicalFinalizedTradeBus6464.Envelope): CanonicalFinalizedTradeBus6464.Envelope {
        assertTrue(CanonicalFinalizedTradeBus6464.publish(e))
        return CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live").single { it.tradeId == e.tradeId }
    }

    @Test fun `a click marks the entry and only for as long as its fill can take`() {
        ManualTrade9727.clicked9727("byHand", 1_000L)
        assertEquals("MANUAL_BUY_9727:PUMP", ManualTrade9727.sourceFor9727("byHand", "PUMP", 31_000L))
        assertEquals("PUMP", ManualTrade9727.sourceFor9727("byHand", "PUMP", 1_000L + 180_001L))
        assertEquals("PUMP", ManualTrade9727.sourceFor9727("byBot", "PUMP", 31_000L))
        assertTrue(ManualTrade9727.ownersTrade9727("RAPID_FLUID_STOP", "MANUAL_BUY_9727:PUMP"))
        assertFalse(ManualTrade9727.ownersTrade9727("RAPID_FLUID_STOP", "PUMP"))
    }

    @Test fun `the bus keeps the money result and refuses it to the learners`() {
        for (e in listOf(env("own-sale-9727", "MANUAL", "PUMP"), env("own-buy-9727", "PROFIT_LOCK", "MANUAL_BUY_9727:PUMP"))) {
            val p = published(e)
            assertFalse(p.learningEligible); assertEquals(ManualTrade9727.WHY_9727, p.learningEligibilityReason)
            assertEquals(0.02, p.realizedPnlSol, 0.0)
        }
        assertTrue(published(env("bot-both-9727", "PROFIT_LOCK", "PUMP")).learningEligible)
    }
}
