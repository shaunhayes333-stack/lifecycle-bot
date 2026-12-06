package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/** Historical classifications and fee observations must survive allocation repairs unchanged. */
class Aate9304HotReadTest {
    private fun row() = Trade(
        side = "SELL", mode = "paper", sol = 1.1, price = 1.1, ts = 1_000L,
        reason = "TAKE_PROFIT", pnlSol = 0.1, pnlPct = 10.0,
        tradingMode = "MOONSHOT", entryPriceSnapshot = 1.0, entryCostSol = 1.0,
    )

    @Test fun everyRecoveryMarkerStillBindsInEveryOriginalField() {
        val markers = listOf("WALLET_RECOVERED", "OPEN_RESTORED", "ADOPTED_FROM_WALLET",
            "RECOVERED_", "RESTORED_", "INVENTORY_RECON", "OBSERVED_MARK_ADOPTION")
        for (marker in markers) {
            val value = "before_${marker.lowercase()}_after"
            val base = row()
            val rows = listOf(base.copy(tradingMode = value), base.copy(reason = value),
                base.copy(proofState = value), base.copy(entryPriceSource = value), base.copy(positionId = value))
            for (trade in rows) assertTrue(marker, StrategyTruthLedger.isRecoveryInventory(trade))
        }
        assertTrue(StrategyTruthLedger.isRecoveryInventory(row().copy(reason = "obſerved_mark_adoption")))
        assertTrue(StrategyTruthLedger.isRecoveryInventory(row().copy(reason = "reﬆored_position")))
        assertFalse(StrategyTruthLedger.isRecoveryInventory(row()))
        assertFalse(StrategyTruthLedger.isRecoveryInventory(row().copy(tradingMode = "RESTO", reason = "RED_")))
        assertFalse(StrategyTruthLedger.isRecoveryInventory(row().copy(reason = "RECOVERED|", positionId = "_")))
    }

    @Test fun largeConfirmedWinnersKeepTheirChainProofAndMissingBasisStillFails() {
        val winner = row().copy(mode = "live", proofState = "LIVE_FINALIZED", pnlPct = 1100.0,
            pnlSol = 11.0, sol = 12.0, price = 12.0)
        assertTrue(LearningPnlSanitizer.inspectTrade(winner, emit = false).ok)
        assertTrue(LearningPnlSanitizer.inspectAccountingTrade8167(winner, emit = false).ok)
        assertEquals("MISSING_ENTRY_COST_BASIS",
            LearningPnlSanitizer.inspectTrade(winner.copy(entryCostSol = 0.0), emit = false).reason)
        val unprovenMismatch = winner.copy(proofState = "LIVE_BROADCAST", pnlSol = -0.5)
        assertEquals("PNL_PCT_SOL_BASIS_MISMATCH",
            LearningPnlSanitizer.inspectTrade(unprovenMismatch, emit = false).reason)
    }

    @Test fun silentValidationKeepsNumericalRejectionsAndAccountingPartialSemantics() {
        assertEquals("PNL_PCT_SOL_BASIS_MISMATCH",
            LearningPnlSanitizer.inspectPct(500.0, "silent", 1.0, -0.5, false).reason)
        assertEquals("PNL_PCT_NOT_FINITE", LearningPnlSanitizer.inspectPct(Double.NaN, emit = false).reason)
        assertEquals("PNL_PCT_BELOW_TOTAL_LOSS", LearningPnlSanitizer.inspectPct(-101.0, emit = false).reason)
        val partial = row().copy(side = "PARTIAL_SELL", pnlPct = -10.0, pnlSol = -0.1, sol = 0.9,
            reason = "PARTIAL_TAKE_PROFIT")
        assertEquals("PARTIAL_BELOW_PROFIT_FLOOR", LearningPnlSanitizer.inspectTrade(partial, emit = false).reason)
        assertTrue(LearningPnlSanitizer.inspectAccountingTrade8167(partial, emit = false).ok)
        assertTrue(LearningPnlSanitizer.inspectTrade(row(), emit = false).ok)
    }

    @Test fun silentCanonicalizationStillCorrectsTheReturnAndPreservesTheOriginalTrigger() {
        val wrong = row().copy(pnlPct = 999.0, pnlSol = -0.5, soldCostBasisSol = 1.0,
            reason = "MOONSHOT_TAKE_PROFIT")
        val corrected = CloseOutcomeLabelSanitizer.canonicalize(wrong, emit = false)
        assertEquals(-50.0, corrected.pnlPct, 0.0)
        assertEquals("MOONSHOT_TAKE_PROFIT", corrected.reason)
        assertEquals(999.0, wrong.pnlPct, 0.0)
        assertTrue(CloseOutcomeLabelSanitizer.inspect(corrected).dirty)
        val live = row().copy(mode = "live", proofState = "LIVE_FINALIZED", pnlPct = 1100.0,
            pnlSol = 11.0, sol = 12.0, price = 12.0)
        assertEquals(live, CloseOutcomeLabelSanitizer.canonicalize(live, emit = false))
    }

    @Test fun feePopulationKeepsTheWholeSideWindowIncludingBothTimeBoundaries() {
        val now = 2_000_000L
        val quotes = ConcurrentHashMap<String, Costs8369.QuoteFee8391>()
        for (i in 1..4) quotes["mint$i|BUY"] = Costs8369.QuoteFee8391(i / 10.0, now)
        assertNull(Costs8369.typicalUltraFeeWindow9304(quotes, "buy", now))
        quotes["boundary|BUY"] = Costs8369.QuoteFee8391(0.5, now - 1_800_000L)
        quotes["old|BUY"] = Costs8369.QuoteFee8391(99.0, now - 1_800_001L)
        quotes["future|BUY"] = Costs8369.QuoteFee8391(99.0, now + 1L)
        quotes["metis|BUY|V6"] = Costs8369.QuoteFee8391(99.0, now)
        quotes["sell|SELL"] = Costs8369.QuoteFee8391(99.0, now)
        quotes["nan|BUY"] = Costs8369.QuoteFee8391(Double.NaN, now)
        quotes["inf|BUY"] = Costs8369.QuoteFee8391(Double.POSITIVE_INFINITY, now)
        assertEquals(0.3, Costs8369.typicalUltraFeeWindow9304(quotes, "buy", now)!!, 0.0)
        quotes["sixth|BUY"] = Costs8369.QuoteFee8391(0.6, now)
        assertEquals(0.35, Costs8369.typicalUltraFeeWindow9304(quotes, "BUY", now)!!, 1e-15)
        assertNull(Costs8369.typicalUltraFeeWindow9304(quotes, "SELL", now))
    }

    @Test fun feeReaderDoesNotCacheChangedValuesOrTruncateAConcurrentMapsOversizePopulation() {
        val quotes = ConcurrentHashMap<String, Costs8369.QuoteFee8391>()
        repeat(2_049) { quotes["$it|BUY"] = Costs8369.QuoteFee8391(it.toDouble(), 100L) }
        assertEquals(1024.0, Costs8369.typicalUltraFeeWindow9304(quotes, "BUY", 100L)!!, 0.0)
        quotes.clear()
        repeat(6) { quotes["$it|BUY"] = Costs8369.QuoteFee8391(Double.MAX_VALUE, 100L) }
        assertEquals(Double.POSITIVE_INFINITY, Costs8369.typicalUltraFeeWindow9304(quotes, "BUY", 100L)!!, 0.0)
        assertNull(Costs8369.typicalUltraFeeWindow9304(quotes, "BUY", 1_800_101L))
    }
}
