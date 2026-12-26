package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.*
import org.junit.Test

class AatePartialLegEconomicsTest {
    private fun leg(partial: Boolean, cost: Double, gross: Double, fee: Double = 0.0) = Trade(
        side = if (partial) "PARTIAL_SELL" else "SELL", mode = "live",
        sol = if (partial) cost else gross, price = 1.0, ts = if (partial) 1_700_000_001_000L else 1_700_000_002_000L,
        reason = "AUTO", sig = if (partial) "sig-partial" else "sig-close",
        mint = "test-slice-mint", positionId = "test-slice-lot", tradingMode = "QUALITY",
        entryTsMs = 1_700_000_000_000L, entryPriceSnapshot = 1.0, entryCostSol = cost,
        remainingQtyToken = if (partial) 1.0 else 0.0, proofState = "LIVE_FINALIZED",
        soldCostBasisSol = cost, grossProceedsSol = gross, feeSol = fee,
        pnlSol = gross - cost, netPnlSol = gross - cost - fee, pnlPct = (gross - cost) / cost * 100.0,
    )

    private fun checkLot(cost: Double, net: Double, vararg legs: Trade) {
        val row = StrategyTruthLedger.clean(legs.toList(), limit = 10).rows.single()
        assertEquals(cost, row.entryCostSol, 1e-12)
        assertEquals(net, row.pnlSol, 1e-12)
        assertEquals(net, row.netPnlSol, 1e-12)
        assertEquals(net / cost * 100.0, row.pnlPct, 1e-9)
    }

    @Test fun sameBendSwapLotFromExecutorOrSignedProjectionHasTheSameReturn() {
        // 7LGZXxyo...:4777:22. Both journal paths name the same basis but encode sol differently.
        val bank = leg(true, 0.007902102249954471, 0.014024204)
        val close = leg(false, 0.023706306750045526, 0.034771275)
        checkLot(0.031608409, 0.017187070, bank.copy(sol = bank.grossProceedsSol), close)
        checkLot(0.031608409, 0.017187070, bank, close)
    }

    @Test fun profitableSliceAboveOneHundredPercentStillOffsetsTheStoppedRunner() {
        // AuJHnrg6...:61567:88, leg net only. The separate entry charge is not in the sell journal.
        val bank = leg(true, 0.012676759, 0.031342118)
        val stop = leg(false, 0.038030277, 0.016414629)
        checkLot(0.050707036, -0.002950289, bank, stop)
    }

    @Test fun usesFeesOnceOnBothLegsAndPreservesAProvenZeroNet() {
        val bank = leg(true, 0.010, 0.013, 0.001)
        val close = leg(false, 0.030, 0.028, 0.001)
        checkLot(0.040, -0.001, bank, close)
        val flat = bank.copy(netPnlSol = 0.0, feeSol = bank.pnlSol)
        checkLot(0.040, -0.003, flat, close)
        checkLot(0.040, 0.002, bank, leg(false, 0.030, 0.031, 0.001).copy(netPnlSol = 0.0))
    }

    @Test fun onlySameModeMintAndPositionContributeAndSignedReplayCountsOnce() {
        val bank = leg(true, 0.010, 0.015)
        val close = leg(false, 0.030, 0.028)
        checkLot(0.040, 0.003, close, bank,
            bank.copy(mode = "paper", proofState = "PAPER_SIMULATED", sig = "paper-fill"),
            bank.copy(mint = "other-mint", sig = "other-mint-fill"),
            bank.copy(positionId = "other-lot", sig = "other-lot-fill"),
            bank.copy(sol = bank.grossProceedsSol, ts = bank.ts + 1L))
    }

    @Test fun legacyPartialUsesSoldNotionalAndDistinctRungsStillCount() {
        val bank = leg(true, 0.010, 0.015).copy(soldCostBasisSol = 0.0, entryCostSol = 0.050,
            netPnlSol = 0.0, proofState = "LIVE_SIG_CONFIRMED")
        checkLot(0.050, 0.008, bank, bank.copy(sig = "another-rung"), leg(false, 0.030, 0.028))
    }

    @Test fun legacyProceedsAndSoldNotionalRoundTripToTheSameLot() {
        val close = leg(false, 0.10, 0.09)
        val bank = leg(true, 0.10, 0.16).copy(soldCostBasisSol = 0.0, grossProceedsSol = 0.0, netPnlSol = 0.0)
        for (mode in listOf("live","paper")) {
            val proof = if (mode == "live") "LIVE_SIG_CONFIRMED" else "PAPER_SIMULATED"
            val end = close.copy(mode = mode, proofState = proof)
            val receipt = bank.copy(mode = mode, proofState = proof, sol = 0.16)
            checkLot(0.20, 0.05, receipt, end, receipt.copy(), end.copy())
            checkLot(0.20, 0.05, receipt.copy(sol = 0.10, entryCostSol = 0.20), end)
        }
    }

    @Test fun legacyLossDoesNotBorrowAnOriginalLotsCost() {
        fun basis(t: Trade) = com.lifecyclebot.engine.truth.TradeSliceEconomics8527.read(t).costBasisSol
        val bank = leg(true, 0.10, 0.06).copy(soldCostBasisSol = 0.0, grossProceedsSol = 0.0, sol = 0.06)
        assertEquals(0.10, basis(bank)!!, 0.0)
        assertEquals(0.06, basis(bank.copy(pnlPct = -100.0 * 0.04 / 0.06))!!, 0.0)
        assertEquals(0.06, basis(bank.copy(grossProceedsSol = 0.02))!!, 0.0)
        assertEquals(0.04, basis(bank.copy(soldCostBasisSol = 0.04))!!, 0.0)
        assertNull(basis(bank.copy(sol = 0.0)))
        assertNull(basis(bank.copy(sol = Double.NaN)))
    }

    @Test fun noMatchingBankLeavesTerminalUntouchedAndAloneTheBankIsNotAClosedTrade() {
        val bank = leg(true, 0.010, 0.015)
        val close = leg(false, 0.030, 0.028)
        assertTrue(StrategyTruthLedger.clean(listOf(bank)).rows.isEmpty())
        assertEquals(close, StrategyTruthLedger.clean(listOf(close)).rows.single())
        assertEquals(close, StrategyTruthLedger.clean(listOf(bank.copy(positionId = ""), close)).rows.single())
    }
}
