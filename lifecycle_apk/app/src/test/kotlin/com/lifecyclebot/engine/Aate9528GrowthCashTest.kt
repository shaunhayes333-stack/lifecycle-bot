package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as E
import com.lifecyclebot.engine.truth.GrowthCash9528 as G
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9528GrowthCashTest {
    private val mint = "Mint9528aaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val position = "LIVE:$mint:10:1"
    private val lane = "MOONSHOT"
    private fun raw(n: Long) = BigInteger.valueOf(n)
    private val buy = E.Buy(10L, "live", position, mint, "coin", "buy-1", 1.0, 0.01,
        raw(10), 100.0, tokenDecimals = 9, quantityScale = 9, lane = lane)

    private fun sale(at: Long, id: String, qty: Long, basis: Double, gross: Double, fees: Double,
                     remain: Long, remBasis: Double, partial: Boolean, reason: String = "PROFIT_LOCK",
                     perf: Double = 0.0) = E.Sell(at, "live", position, mint, "coin", id, partial,
        raw(qty), basis, gross, fees, gross - fees, gross - basis, (gross - basis) / basis * 100.0,
        raw(remain), remBasis, solUsdAtExit = 100.0, performanceFeeSol8391 = perf,
        confirmedSignature8422 = "confirmed-$id", exitReason8422 = reason)
    private val part = sale(20L, "part-1", 4, 0.4, 0.6, 0.02, 6, 0.6, true)
    private val last = sale(30L, "final-1", 6, 0.6, 0.65, 0.01, 0, 0.0, false, perf = 0.005)
    private val lot = G.Lot("live", mint, lane, position, 40L, 0.21, 21.0)
    private val events: List<E.Event> get() = listOf(buy, part, last)

    private fun known(l: G.Lot = lot, es: List<E.Event> = events): G.Cash {
        val result = G.reconcile(l, es)
        assertTrue("Expected recorded whole-lot cash: $result", result is G.Result.Known)
        return (result as G.Result.Known).cash
    }
    private fun unknown(reason: G.Reason, l: G.Lot = lot, es: List<E.Event> = events) {
        val result = G.reconcile(l, es)
        assertTrue("Expected $reason: $result", result is G.Result.Unknown)
        assertEquals(reason, (result as G.Result.Unknown).reason)
    }

    @Test fun allPartialsAndFinalReconcileOnceWithActualCapitalAndRecordedFees() {
        val cash = known()
        assertEquals(1.0, cash.principalSol, 0.0)
        assertEquals(0.01, cash.entryFeesSol, 0.0)
        assertEquals(0.03, cash.exitFeesSol, 1e-12)
        assertEquals(0.005, cash.performanceFeesSol, 0.0)
        assertEquals(0.04, cash.totalRecordedFeesSol, 1e-12)
        assertEquals(1.25, cash.grossProceedsSol, 1e-12)
        assertEquals(1.22, cash.netProceedsSol, 1e-12)
        assertEquals(0.21, cash.netAfterCostSol, 1e-12)
        assertEquals(1.01, cash.capitalSpentSol, 0.0)
        assertEquals(21.0, cash.principalReturnPct, 1e-10)
        assertEquals(0.21 / 1.01 * 100.0, cash.netPctOnCapitalSpent, 1e-10)
        assertEquals(raw(10), cash.boughtRaw); assertEquals(raw(10), cash.soldRaw)
        assertEquals(1, cash.buyLegs); assertEquals(2, cash.sellLegs)
        assertEquals(10L, cash.firstBuyAtMs); assertEquals(30L, cash.finalSellAtMs)
        assertEquals("final-1", cash.finalReceiptId)
        assertEquals(G.SaleControl.NON_MANUAL, cash.saleControl)
    }

    @Test fun allSaleLegsDetermineManualMixedAndNonManualClassification() {
        for (reason in listOf("MANUAL", "manual_sell", "OPERATOR_CLOSE", "user_exit")) {
            val mixed = known(es = listOf(buy, part.copy(exitReason8422 = reason), last))
            assertEquals(G.SaleControl.MIXED, mixed.saleControl)
            assertEquals(1, mixed.manualLegs); assertEquals(1, mixed.nonManualLegs)
            assertEquals(G.SaleControl.MANUAL, known(es = listOf(buy,
                part.copy(exitReason8422 = reason), last.copy(exitReason8422 = reason))).saleControl)
        }
        assertEquals(G.SaleControl.MIXED, known(es = listOf(buy, part, last.copy(exitReason8422 = "MANUAL"))).saleControl)
        assertEquals(G.SaleControl.UNKNOWN, known(es = listOf(buy, part.copy(exitReason8422 = ""), last)).saleControl)
    }

    @Test fun zeroProceedsTotalLossRemainsKnownIncludingRecordedEntryFees() {
        val loss = sale(30, "zero-final", 10, 1.0, 0.0, 0.0, 0, 0.0, false, "HARD_STOP")
        val cash = known(lot.copy(canonicalNetSol = -1.01, canonicalReturnPct = -101.0), listOf(buy, loss))
        assertEquals(0.0, cash.netProceedsSol, 0.0)
        assertEquals(-1.01, cash.netAfterCostSol, 0.0)
        assertEquals(-100.0, cash.netPctOnCapitalSpent, 0.0)
        val noEntryFee = buy.copy(entryFeesSol = 0.0)
        assertEquals(-100.0, known(lot.copy(canonicalNetSol = -1.0, canonicalReturnPct = -100.0),
            listOf(noEntryFee, loss)).principalReturnPct, 0.0)
    }

    @Test fun extremeFiniteWinnersAreNotClippedOrRestated() {
        val entry = buy.copy(executedCostSol = 0.01, entryFeesSol = 0.0)
        val exit = sale(30, "large-final", 10, 0.01, 2.01, 0.0, 0, 0.0, false)
        val cash = known(lot.copy(canonicalNetSol = 2.0, canonicalReturnPct = 20_000.0), listOf(entry, exit))
        assertEquals(20_000.0, cash.principalReturnPct, 1e-9)
        assertEquals(20_000.0, cash.netPctOnCapitalSpent, 1e-9)
        assertEquals(2.0, cash.netAfterCostSol, 1e-12)
    }

    @Test fun aFlatWholeLotStillHasActualReadableCapital() {
        val entry = buy.copy(entryFeesSol = 0.0)
        val exit = sale(30, "flat-final", 10, 1.0, 1.0, 0.0, 0, 0.0, false)
        val cash = known(lot.copy(canonicalNetSol = 0.0, canonicalReturnPct = 0.0), listOf(entry, exit))
        assertEquals(1.0, cash.capitalSpentSol, 0.0)
        assertEquals(0.0, cash.netPctOnCapitalSpent, 0.0)
    }

    @Test fun chronologyAllowsARealTopUpAfterPartialButNeverRetroactiveFunding() {
        val topUp = buy.copy(atMs = 25, idempotencyKey = "buy-2", executedCostSol = 0.4,
            entryFeesSol = 0.02, filledQty = raw(4))
        val partial = part.copy(exitFeesSol = 0.0, netProceedsSol = 0.6)
        val final = sale(30, "topup-final", 10, 1.0, 1.2, 0.01, 0, 0.0, false)
        val cash = known(lot.copy(canonicalNetSol = 0.36, canonicalReturnPct = 0.36 / 1.4 * 100.0),
            listOf(final, topUp, partial, buy))
        assertEquals(1.4, cash.principalSol, 1e-12)
        assertEquals(1.43, cash.capitalSpentSol, 1e-12)
        assertEquals(raw(14), cash.soldRaw)
        val small = buy.copy(filledQty = raw(5), executedCostSol = 0.5, entryFeesSol = 0.0)
        val future = small.copy(atMs = 30, idempotencyKey = "future-buy")
        val oversell = sale(20, "too-early-final", 10, 1.0, 1.21, 0.0, 0, 0.0, false)
        unknown(G.Reason.QUANTITY_MISMATCH, es = listOf(small, oversell, future))
    }

    @Test fun aLaterReentryCannotRepairThisLotsMissingOriginalBuy() {
        val later = buy.copy(atMs = 50, positionId = "$position:reentry", idempotencyKey = "reentry-buy")
        unknown(G.Reason.NO_BUY_RECEIPT, es = listOf(part, last))
        unknown(G.Reason.POSITION_MISMATCH, es = listOf(later.copy(atMs = 10), part, last))
        unknown(G.Reason.POSITION_MISMATCH, es = events + later)
        unknown(G.Reason.POSITION_MISMATCH, es = listOf(buy.copy(positionId = "legacy-$position"), part, last))
    }

    @Test fun modeAndForeignMintConflictsRemainVisibleWithinAPositionGroup() {
        unknown(G.Reason.MODE_MISMATCH, es = listOf(buy, part.copy(mode = "paper"), last))
        unknown(G.Reason.MINT_MISMATCH, es = listOf(buy, part.copy(mint = mint.dropLast(1) + "b"), last))
        unknown(G.Reason.LANE_MISMATCH, es = listOf(buy.copy(lane = "EXPRESS"), part, last))
        unknown(G.Reason.LANE_MISMATCH, es = listOf(buy.copy(lane = ""), part, last))
        // PAPER is explicitly its own receipt population; it does not inherit LIVE signature proof or authority.
        val paper = listOf(buy.copy(mode = "paper"), part.copy(mode = "paper", confirmedSignature8422 = ""),
            last.copy(mode = "paper", confirmedSignature8422 = ""))
        assertEquals("paper", known(lot.copy(mode = "paper"), paper).lot.mode)
    }

    @Test fun uniqueReceiptIdsAndAConfirmedFinalAreRequired() {
        unknown(G.Reason.DUPLICATE_RECEIPT_ID, es = listOf(buy, part, part, last))
        unknown(G.Reason.DUPLICATE_RECEIPT_ID, es = listOf(buy, part, last.copy(idempotencyKey = part.idempotencyKey)))
        unknown(G.Reason.MISSING_RECEIPT_ID, es = listOf(buy.copy(idempotencyKey = ""), part, last))
        unknown(G.Reason.MISSING_FINAL_RECEIPT, es = listOf(buy, part))
        unknown(G.Reason.UNCONFIRMED_FINAL_RECEIPT, es = listOf(buy, part, last.copy(confirmedSignature8422 = "")))
        unknown(G.Reason.NO_EVENTS, es = emptyList())
    }

    @Test fun everyLiveSellLegHasIndependentSignatureProof() {
        // Identical arithmetic and final receipt cannot cure a missing partial proof.
        val unsigned = listOf(buy, part.copy(confirmedSignature8422 = ""), last)
        unknown(G.Reason.UNCONFIRMED_PARTIAL_RECEIPT, es = unsigned)
        unknown(G.Reason.UNCONFIRMED_PARTIAL_RECEIPT,
            es = listOf(buy, part.copy(confirmedSignature8422 = " " + part.confirmedSignature8422), last))
        // Same settled signature, distinct storage keys and quantities: still not two settlements.
        unknown(G.Reason.DUPLICATE_LIVE_SELL_SIGNATURE,
            es = listOf(buy, part, last.copy(confirmedSignature8422 = part.confirmedSignature8422)))
        assertEquals(0.21, known().netAfterCostSol, 1e-12)
        val paper = listOf(buy.copy(mode = "paper"), part.copy(mode = "paper", confirmedSignature8422 = ""),
            last.copy(mode = "paper", confirmedSignature8422 = ""))
        assertEquals(0.21, known(lot.copy(mode = "paper"), paper).netAfterCostSol, 1e-12)
    }

    @Test fun clockTiesFutureReceiptsAndEventsAfterFinalAreNotReorderedIntoProof() {
        unknown(G.Reason.AMBIGUOUS_EVENT_TIME, es = listOf(buy, part.copy(atMs = buy.atMs), last))
        unknown(G.Reason.INVALID_EVENT_TIME, es = listOf(buy.copy(atMs = 0), part, last))
        unknown(G.Reason.EVENT_AFTER_CLOSE, l = lot.copy(closeAtMs = 29))
        unknown(G.Reason.EVENT_AFTER_FINAL, es = events + buy.copy(atMs = 35, idempotencyKey = "late-topup"))
    }

    @Test fun wrongQuantityAllocationRemnantAndScaleRemainUnknown() {
        unknown(G.Reason.QUANTITY_MISMATCH, es = listOf(buy, part.copy(soldQty = raw(11)), last))
        unknown(G.Reason.QUANTITY_MISMATCH, es = listOf(buy, part.copy(remainingQty = raw(5)), last))
        unknown(G.Reason.BASIS_MISMATCH, es = listOf(buy, part.copy(allocatedCostBasisSol = 0.41), last))
        unknown(G.Reason.BASIS_MISMATCH, es = listOf(buy, part.copy(remainingCostBasisSol = 0.59), last))
        unknown(G.Reason.QUANTITY_MISMATCH, es = listOf(buy, part, last.copy(partial = true)))
        unknown(G.Reason.QUANTITY_SCALE_MISMATCH, es = listOf(buy, buy.copy(atMs = 15,
            idempotencyKey = "different-scale", quantityScale = 6), part, last))
    }

    @Test fun feesCannotBeLostDoubledOrHiddenByAnAgreedWholeReturn() {
        unknown(G.Reason.FEE_MISMATCH, es = listOf(buy, part, last.copy(netProceedsSol = 0.65)))
        unknown(G.Reason.FEE_MISMATCH, es = listOf(buy, part, last.copy(exitFeesSol = -0.01)))
        unknown(G.Reason.FEE_MISMATCH, es = listOf(buy, part, last.copy(performanceFeeSol8391 = 0.02)))
        unknown(G.Reason.LEG_PNL_MISMATCH, es = listOf(buy, part, last.copy(realizedPnlSol = 0.04)))
        unknown(G.Reason.LEG_PNL_MISMATCH, es = listOf(buy, part, last.copy(realizedReturnPct = 15.0)))
        unknown(G.Reason.CANONICAL_NET_MISMATCH, l = lot.copy(canonicalNetSol = 0.22))
        unknown(G.Reason.CANONICAL_RETURN_MISMATCH, l = lot.copy(canonicalReturnPct = 22.0))
        unknown(G.Reason.BASIS_DERIVED_RECEIPT, es = listOf(buy, part.copy(basisDerived8418 = true), last))
    }

    @Test fun twoX2NitajObservedFillCannotBecomeCashAtTheImpliedDenominator() {
        // Retained 9493 conflict: the confirmed episode recorded 0.050603087 SOL, while the
        // canonical -0.007555217 SOL / -14.439867629493072% pair implies 0.052321927 SOL.
        // Keep the receipt internally exact, then prove the conflicting canonical percent is
        // unavailable to growth accounting rather than silently replacing the observed fill.
        val observedFill = 0.050603087
        val net = -0.007555217
        val proceeds = observedFill + net
        val conflictBuy = buy.copy(executedCostSol = observedFill, entryFeesSol = 0.0)
        val conflictSell = sale(30, "2X2Nitaj-final", 10, observedFill, proceeds, 0.0,
            0, 0.0, false, "PROTECTIVE_EXIT").copy(
            realizedPnlSol = net,
            realizedReturnPct = net / observedFill * 100.0
        )
        unknown(G.Reason.CANONICAL_RETURN_MISMATCH,
            lot.copy(canonicalNetSol = net, canonicalReturnPct = -14.439867629493072),
            listOf(conflictBuy, conflictSell))
        assertEquals(0.052321927, net / (-14.439867629493072 / 100.0), 1e-12)
    }

    @Test fun invalidFiniteDomainsAreUnavailableRatherThanWinsOrLosses() {
        unknown(G.Reason.INVALID_CANONICAL_VALUE, l = lot.copy(canonicalReturnPct = Double.NaN))
        unknown(G.Reason.INVALID_CANONICAL_VALUE, l = lot.copy(canonicalNetSol = Double.POSITIVE_INFINITY))
        unknown(G.Reason.INVALID_BUY, es = listOf(buy.copy(executedCostSol = Double.NaN), part, last))
        unknown(G.Reason.INVALID_BUY, es = listOf(buy.copy(entryFeesSol = -0.01), part, last))
        unknown(G.Reason.INVALID_SELL, es = listOf(buy, part, last.copy(grossProceedsSol = Double.NaN)))
    }

    @Test fun smallLegTolerancesCannotAccumulateIntoAnUnreconciledWholeLot() {
        val extra = 0.75e-9
        unknown(G.Reason.FEE_MISMATCH,
            l = lot.copy(canonicalNetSol = 0.21 + 2 * extra, canonicalReturnPct = (0.21 + 2 * extra) * 100.0),
            es = listOf(buy, part.copy(netProceedsSol = part.netProceedsSol + extra),
                last.copy(netProceedsSol = last.netProceedsSol + extra)))
    }

    @Test fun rawQuantitiesBeyondDoubleIntegerPrecisionStillReconcileExactly() {
        val huge = BigInteger.TEN.pow(350)
        val entry = buy.copy(filledQty = huge, entryFeesSol = 0.0)
        val final = sale(30, "huge-raw-final", 10, 1.0, 1.25, 0.0, 0, 0.0, false).copy(soldQty = huge)
        val cash = known(lot.copy(canonicalNetSol = 0.25, canonicalReturnPct = 25.0), listOf(entry, final))
        assertEquals(huge, cash.boughtRaw); assertEquals(huge, cash.soldRaw)
        assertEquals(25.0, cash.principalReturnPct, 0.0)
    }
}
