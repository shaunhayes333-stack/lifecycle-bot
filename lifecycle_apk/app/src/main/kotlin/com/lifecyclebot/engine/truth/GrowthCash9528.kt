package com.lifecyclebot.engine.truth

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/**
 * Reporting-only cash witness for one exact closed lot. The caller groups the journal once by exact mode and
 * position ID; it must not filter by mint and hide a conflicting receipt. No identity is repaired or inferred here.
 * Every live sale needs its own recorded finalized signature, including partials.
 * Recorded fees (including historical defaults of zero) are journal evidence, not independent wallet reconciliation.
 * NON_MANUAL classifies sale reasons only; it does not prove automatic entry or grant any trading/learning authority.
 */
internal object GrowthCash9528 {
    data class Lot(val mode: String, val mint: String, val lane: String, val positionId: String,
                   val closeAtMs: Long, val canonicalNetSol: Double, val canonicalReturnPct: Double)

    enum class SaleControl { MANUAL, MIXED, NON_MANUAL, UNKNOWN }
    enum class Reason {
        INVALID_LOT_IDENTITY, UNSUPPORTED_MODE, INVALID_CANONICAL_VALUE, NO_EVENTS,
        MODE_MISMATCH, POSITION_MISMATCH, MINT_MISMATCH, LANE_MISMATCH,
        MISSING_RECEIPT_ID, DUPLICATE_RECEIPT_ID, INVALID_EVENT_TIME, EVENT_AFTER_CLOSE,
        AMBIGUOUS_EVENT_TIME, EVENT_AFTER_FINAL, NO_BUY_RECEIPT, MISSING_FINAL_RECEIPT,
        UNCONFIRMED_PARTIAL_RECEIPT, UNCONFIRMED_FINAL_RECEIPT, DUPLICATE_LIVE_SELL_SIGNATURE,
        INVALID_BUY, QUANTITY_SCALE_MISMATCH, INVALID_SELL,
        BASIS_DERIVED_RECEIPT, QUANTITY_MISMATCH, BASIS_MISMATCH, FEE_MISMATCH,
        LEG_PNL_MISMATCH, CANONICAL_NET_MISMATCH, CANONICAL_RETURN_MISMATCH, ARITHMETIC_INVALID
    }
    sealed class Result {
        data class Known(val cash: Cash) : Result()
        data class Unknown(val reason: Reason, val receiptId: String = "") : Result()
    }

    data class Cash(
        val lot: Lot, val principalSol: Double, val entryFeesSol: Double, val exitFeesSol: Double,
        val performanceFeesSol: Double, val grossProceedsSol: Double, val netProceedsSol: Double,
        val netAfterCostSol: Double, val principalReturnPct: Double, val boughtRaw: BigInteger,
        val soldRaw: BigInteger, val quantityScale: Int, val firstBuyAtMs: Long, val finalSellAtMs: Long,
        val buyLegs: Int, val sellLegs: Int, val saleControl: SaleControl, val manualLegs: Int,
        val nonManualLegs: Int, val unknownControlLegs: Int, val finalReceiptId: String,
        val confirmedFinalSignature: String
    ) {
        val capitalSpentSol: Double get() = principalSol + entryFeesSol
        val netPctOnCapitalSpent: Double get() = netAfterCostSol / capitalSpentSol * 100.0
        val totalRecordedFeesSol: Double get() = entryFeesSol + exitFeesSol
    }

    // One lamport plus floating-point noise. Do not give large percentage discrepancies a relative-PnL allowance.
    private fun agrees(a: Double, b: Double): Boolean = a.isFinite() && b.isFinite() &&
        kotlin.math.abs(a - b) <= 1e-9 + 1e-13 * maxOf(kotlin.math.abs(a), kotlin.math.abs(b))

    fun reconcile(lot: Lot, events: List<EconomicEventSchema6464.Event>): Result {
        if (listOf(lot.mint, lot.lane, lot.positionId).any { it.isBlank() || it != it.trim() } || lot.closeAtMs <= 0L)
            return Result.Unknown(Reason.INVALID_LOT_IDENTITY)
        if (lot.mode != "live" && lot.mode != "paper") return Result.Unknown(Reason.UNSUPPORTED_MODE)
        if (!lot.canonicalNetSol.isFinite() || !lot.canonicalReturnPct.isFinite())
            return Result.Unknown(Reason.INVALID_CANONICAL_VALUE)
        if (events.isEmpty()) return Result.Unknown(Reason.NO_EVENTS)
        val state = State(lot)
        // Sorting this lot does not move a future top-up before a sale. Equal clocks have no causal order proof.
        for (event in events.sortedBy { it.atMs }) {
            state.identity(event)?.let { return Result.Unknown(it, event.idempotencyKey) }
            val failure = when (event) {
                is EconomicEventSchema6464.Buy -> state.buy(event)
                is EconomicEventSchema6464.Sell -> state.sell(event)
            }
            if (failure != null) return Result.Unknown(failure, event.idempotencyKey)
        }
        return state.finish()
    }

    private class State(val lot: Lot) {
        val ids = HashSet<String>()
        val liveSellSignatures = HashSet<String>()
        var previousAt = 0L
        var firstBuyAt = 0L
        var principal = 0.0
        var unallocated = 0.0
        var entryFees = 0.0
        var exitFees = 0.0
        var performanceFees = 0.0
        var gross = 0.0
        var proceeds = 0.0
        var bought = BigInteger.ZERO
        var sold = BigInteger.ZERO
        var scale = -1
        var buys = 0
        var sales = 0
        var manual = 0
        var nonManual = 0
        var unknownControl = 0
        var terminal: EconomicEventSchema6464.Sell? = null

        fun identity(e: EconomicEventSchema6464.Event): Reason? {
            if (e.mode != lot.mode) return Reason.MODE_MISMATCH
            if (e.positionId != lot.positionId) return Reason.POSITION_MISMATCH
            if (e.mint != lot.mint) return Reason.MINT_MISMATCH
            if (e.idempotencyKey.isBlank()) return Reason.MISSING_RECEIPT_ID
            if (!ids.add(e.idempotencyKey)) return Reason.DUPLICATE_RECEIPT_ID
            if (e.atMs <= 0L) return Reason.INVALID_EVENT_TIME
            if (e.atMs > lot.closeAtMs) return Reason.EVENT_AFTER_CLOSE
            if (e.atMs <= previousAt) return Reason.AMBIGUOUS_EVENT_TIME
            if (terminal != null) return Reason.EVENT_AFTER_FINAL
            previousAt = e.atMs
            return null
        }

        fun buy(e: EconomicEventSchema6464.Buy): Reason? {
            if (e.lane != lot.lane) return Reason.LANE_MISMATCH
            if (e.filledQty.signum() <= 0 || !e.executedCostSol.isFinite() || e.executedCostSol <= 0.0 ||
                !e.entryFeesSol.isFinite() || e.entryFeesSol < 0.0 || e.quantityScale !in 0..18) return Reason.INVALID_BUY
            if (scale >= 0 && scale != e.quantityScale) return Reason.QUANTITY_SCALE_MISMATCH
            if (buys == 0) firstBuyAt = e.atMs
            scale = e.quantityScale
            principal += e.executedCostSol
            unallocated += e.executedCostSol
            entryFees += e.entryFeesSol
            bought += e.filledQty
            buys++
            return if (principal.isFinite() && unallocated.isFinite() && entryFees.isFinite()) null else Reason.ARITHMETIC_INVALID
        }

        fun sell(e: EconomicEventSchema6464.Sell): Reason? {
            if (buys == 0) return Reason.NO_BUY_RECEIPT
            if (e.basisDerived8418) return Reason.BASIS_DERIVED_RECEIPT
            if (lot.mode == "live") {
                val sig = e.confirmedSignature8422
                if (sig.isBlank() || sig != sig.trim())
                    return if (e.partial) Reason.UNCONFIRMED_PARTIAL_RECEIPT else Reason.UNCONFIRMED_FINAL_RECEIPT
                // A different persistence key cannot make one signed settlement into two cash legs.
                if (!liveSellSignatures.add(sig)) return Reason.DUPLICATE_LIVE_SELL_SIGNATURE
            }
            if (e.soldQty.signum() <= 0 || e.remainingQty.signum() < 0 ||
                !e.grossProceedsSol.isFinite() || e.grossProceedsSol < 0.0 ||
                !e.netProceedsSol.isFinite() || e.netProceedsSol < 0.0) return Reason.INVALID_SELL
            if (!e.exitFeesSol.isFinite() || e.exitFeesSol < 0.0 || !e.performanceFeeSol8391.isFinite() ||
                e.performanceFeeSol8391 < 0.0 || e.performanceFeeSol8391 > e.exitFeesSol + 1e-9 ||
                !agrees(e.grossProceedsSol - e.exitFeesSol, e.netProceedsSol)) return Reason.FEE_MISMATCH
            val remainingBefore = bought - sold
            if (remainingBefore.signum() <= 0 || e.soldQty > remainingBefore ||
                remainingBefore - e.soldQty != e.remainingQty) return Reason.QUANTITY_MISMATCH
            val fraction = BigDecimal(e.soldQty).divide(BigDecimal(remainingBefore), MathContext.DECIMAL128).toDouble()
            val allocated = unallocated * fraction
            if (e.allocatedCostBasisSol <= 0.0 || !agrees(allocated, e.allocatedCostBasisSol) ||
                !agrees(unallocated - e.allocatedCostBasisSol, e.remainingCostBasisSol)) return Reason.BASIS_MISMATCH
            // recordSell's durable leg fields are GROSS PnL; entry/exit fees are subtracted once at whole-lot finish.
            if (!agrees(e.grossProceedsSol - e.allocatedCostBasisSol, e.realizedPnlSol) ||
                !agrees(e.realizedPnlSol, e.allocatedCostBasisSol * (e.realizedReturnPct / 100.0))) return Reason.LEG_PNL_MISMATCH
            if (e.partial && e.remainingQty.signum() <= 0 || !e.partial && e.remainingQty.signum() != 0)
                return Reason.QUANTITY_MISMATCH
            unallocated -= e.allocatedCostBasisSol
            sold += e.soldQty
            gross += e.grossProceedsSol
            proceeds += e.netProceedsSol
            exitFees += e.exitFeesSol
            performanceFees += e.performanceFeeSol8391
            sales++
            when {
                e.exitReason8422.isBlank() -> unknownControl++
                manualReason(e.exitReason8422) -> manual++
                else -> nonManual++
            }
            if (!e.partial) terminal = e
            return null
        }

        fun finish(): Result {
            val last = terminal ?: return Result.Unknown(Reason.MISSING_FINAL_RECEIPT)
            if (bought != sold || !agrees(unallocated, 0.0)) return Result.Unknown(Reason.QUANTITY_MISMATCH)
            val capital = principal + entryFees
            val net = proceeds - capital
            val pct = net / principal * 100.0
            if (!(principal > 0.0 && capital > 0.0) ||
                listOf(capital, net, pct, gross, proceeds, exitFees, performanceFees, entryFees + exitFees).any { !it.isFinite() })
                return Result.Unknown(Reason.ARITHMETIC_INVALID)
            if (!agrees(gross - exitFees, proceeds)) return Result.Unknown(Reason.FEE_MISMATCH)
            if (!agrees(net, lot.canonicalNetSol)) return Result.Unknown(Reason.CANONICAL_NET_MISMATCH)
            if (!agrees(net, principal * (lot.canonicalReturnPct / 100.0)))
                return Result.Unknown(Reason.CANONICAL_RETURN_MISMATCH)
            val control = when {
                manual > 0 && nonManual > 0 -> SaleControl.MIXED
                unknownControl > 0 -> SaleControl.UNKNOWN
                manual > 0 -> SaleControl.MANUAL
                else -> SaleControl.NON_MANUAL
            }
            return Result.Known(Cash(lot, principal, entryFees, exitFees, performanceFees, gross, proceeds,
                net, pct, bought, sold, scale, firstBuyAt, last.atMs, buys, sales, control, manual, nonManual,
                unknownControl, last.idempotencyKey, last.confirmedSignature8422))
        }
    }

    private fun manualReason(reason: String): Boolean = reason.contains("MANUAL", ignoreCase = true) ||
        reason.startsWith("OPERATOR_", ignoreCase = true) || reason.startsWith("USER_", ignoreCase = true)
}
