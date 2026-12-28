package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Trade
import java.math.BigInteger
import kotlin.math.abs

/** Accounting projections repair the wallet/journal, not a strategy's realised trade outcome. */
object AccountingCorrection9865 {
    const val PAPER_PROOF = "PAPER_ACCOUNTING_CORRECTION_9865"
    const val EXCLUDED = "ACCOUNTING_CORRECTION_NOT_STRATEGY_EVIDENCE_9865"

    fun isCorrection(reason: String, economicEventId: String): Boolean =
        economicEventId.startsWith("REBUILT7360:") ||
            economicEventId.startsWith("REBUILT7360CANON8585:") ||
            economicEventId.startsWith("PAPER6619:ORPHAN_REFUND:") ||
            economicEventId.startsWith("PAPER6619:ORPHAN_WRITE_OFF_8765:") ||
            reason.equals("JOURNAL_REBUILT_FROM_RECEIPT_7360", true) ||
            reason.equals("JOURNAL_REBUILT_FROM_CANONICAL_8585", true) ||
            reason.equals("ORPHANED_LOT_WRITTEN_OFF_8765", true) ||
            reason.equals("CLOSED_BALANCE_ZERO_UNATTRIBUTED", true) ||
            reason.contains("CROSS_ASSET_HISTORY_REPAIR_6660", true) ||
            reason.contains("CROSS_ASSET_CANONICAL_OPEN_6659", true)

    fun isCorrection(t: Trade): Boolean =
        isCorrection(t.reason, t.economicEventId) ||
            isCorrection(t.originalExitReason, t.economicEventId) ||
            t.proofState.equals(PAPER_PROOF, true) || t.proofState.equals("LIVE_ZERO_UNATTRIBUTED_9184", true)

    /** Only the known journal-repair event families with an exact recorded lot may encode absent execution price. */
    fun projectedPaperClose(t: Trade): Boolean = t.mode.equals("paper", true) &&
        t.side.equals("SELL", true) && t.positionId.isNotBlank() && t.mint.isNotBlank() &&
        t.proofState.equals(PAPER_PROOF, true) && t.canonicalConsumedRaw.signum() > 0 &&
        t.remainingRawQty == BigInteger.ZERO && t.price == 0.0 &&
        when {
            t.reason == "JOURNAL_REBUILT_FROM_RECEIPT_7360" -> t.economicEventId.startsWith("REBUILT7360:")
            t.reason == "JOURNAL_REBUILT_FROM_CANONICAL_8585" -> t.economicEventId.startsWith("REBUILT7360CANON8585:${t.positionId}:")
            t.reason == "ORPHANED_LOT_WRITTEN_OFF_8765" -> t.economicEventId.startsWith("PAPER6619:ORPHAN_WRITE_OFF_8765:${t.positionId}:")
            else -> false
        } && exactCloseEconomics(t)

    fun exactCloseEconomics(t: Trade): Boolean {
        if (!t.grossProceedsSol.isFinite() || t.grossProceedsSol < 0.0 ||
            !t.soldCostBasisSol.isFinite() || t.soldCostBasisSol <= 0.0 ||
            !t.feeSol.isFinite() || t.feeSol < 0.0 || t.feeSol > t.grossProceedsSol + 1e-9) return false
        val net = t.grossProceedsSol - t.soldCostBasisSol - t.feeSol
        return t.sol.isFinite() && abs(t.sol - t.grossProceedsSol) <= 1e-9 &&
            t.entryCostSol.isFinite() && abs(t.entryCostSol - t.soldCostBasisSol) <= 1e-9 &&
            t.pnlSol.isFinite() && abs(t.pnlSol - net) <= 1e-9 &&
            t.netPnlSol.isFinite() && abs(t.netPnlSol - net) <= 1e-9
    }

    private data class LotKey(val mode: String, val mint: String, val positionId: String)

    /** The correction may be a partial leg of another terminal. Never grade that incomplete whole-position outcome. */
    fun strategyRows(rows: List<Trade>): List<Trade> {
        if (rows.none(::isCorrection)) return rows
        fun key(t: Trade) = LotKey(t.mode.lowercase(), t.mint, t.positionId)
        val corrected = rows.asSequence().filter(::isCorrection).filter { it.positionId.isNotBlank() }.map(::key).toHashSet()
        return rows.filter { !isCorrection(it) && (it.positionId.isBlank() || key(it) !in corrected) }
    }
}
