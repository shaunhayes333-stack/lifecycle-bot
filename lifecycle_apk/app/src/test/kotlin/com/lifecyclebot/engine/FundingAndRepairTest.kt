package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.FundingQuote
import org.junit.Assert.*
import org.junit.Test

class FundingAndRepairTest {
    @Test fun stableFundedEntryCannotUseAnExitLadder() {
        for (stable in listOf(ChainLaunchFeed8179.USDC_8179, ChainLaunchFeed8179.USDT_8179)) {
            assertTrue(FundingQuote.stableEntry(stable, "target", "sol"))
            assertFalse(FundingQuote.stableEntry(stable, "sol", "sol"))
            assertFalse(FundingQuote.stableEntry("target", stable, "sol"))
        }
        for (bps in listOf(1, 25, 150, 500, 1500, 2500)) assertEquals(minOf(500, bps), FundingQuote.entryBps(bps))
    }

    @Test fun projectionKeepsItsAccountingButCannotTrain() {
        val closed = Trade("SELL", "paper", 1.1, 1.1, 2L, reason = "RUNNER_GREEN_FLOOR",
            pnlSol = 0.1, pnlPct = 10.0, entryCostSol = 1.0, entryPriceSnapshot = 1.0)
        assertTrue(LearningPnlSanitizer.isTrainableTrade(closed))
        val projection = closed.copy(reason = HistoryRepairHive8339.REPAIR_REASON_8339)
        assertTrue(LearningPnlSanitizer.inspectAccountingTrade8167(projection, emit = false).ok)
        assertFalse(LearningPnlSanitizer.isTrainableTrade(projection))
        assertFalse(LearningPnlSanitizer.isTrainableTrade(projection.copy(side = "PARTIAL_SELL")))
    }

    @Test fun nonFiniteFallbackCannotTriggerAProfitSale() {
        assertNull(GreenFloor8363.fallbackComparison9633(Double.POSITIVE_INFINITY, 1.30, 100L, 93.0, 6.0))
        assertNull(GreenFloor8363.fallbackComparison9633(1.0, Double.POSITIVE_INFINITY, 100L, 93.0, 6.0))
    }
}
