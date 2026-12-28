package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Trade
import java.math.BigInteger
import kotlin.math.abs

/** Closed canonical totals minus exact already-journalled economics. Never invent a missing entry, price, or receipt. */
internal object ResidualJournalProjection9865 {
    data class Residual(val gross: Double, val fees: Double)
    private fun close(a: Double, b: Double) = a.isFinite() && b.isFinite() && abs(a - b) <= 1e-8

    fun remainder(pos: CanonicalPositionAuthority6441.Position, openRaw: BigInteger, openBasis: Double,
                  buys: List<Trade>, priorSells: List<Trade>): Residual? {
        if (pos.mode != "paper" || pos.lifecycle != CanonicalPositionAuthority6441.Lifecycle.CLOSED ||
            pos.remainingQtyRaw.signum() != 0 || pos.originalQtyRaw.signum() <= 0 ||
            openRaw.signum() <= 0 || !openBasis.isFinite() || openBasis <= 0.0 ||
            !pos.realizedProceedsSol.isFinite() || pos.realizedProceedsSol < 0.0 || !pos.feesSol.isFinite() || pos.feesSol < 0.0 ||
            !close(pos.entryCostSol, pos.soldCostBasisSol) || buys.isEmpty()) return null
        fun identity(t: Trade) = t.mode.equals("paper", true) && t.mint == pos.mint &&
            t.positionId == pos.positionId && t.economicEventId.isNotBlank()
        if (buys.any { !identity(it) || !it.side.equals("BUY", true) || it.entryRawQty.signum() <= 0 ||
                    it.tokenDecimals != pos.quantityScale || !it.sol.isFinite() || it.sol <= 0.0 ||
                    !it.feeSol.isFinite() || it.feeSol < 0.0 } ||
            buys.map { it.economicEventId }.toSet().size != buys.size) return null
        val boughtRaw = buys.fold(BigInteger.ZERO) { a, b -> a + b.entryRawQty }
        if (boughtRaw != pos.originalQtyRaw || !close(buys.sumOf { it.sol }, pos.entryCostSol)) return null
        if (priorSells.any { !identity(it) || !it.side.equals("PARTIAL_SELL", true) || AccountingCorrection9865.isCorrection(it) ||
                    it.tokenDecimals != pos.quantityScale || it.canonicalConsumedRaw.signum() <= 0 ||
                    !it.soldCostBasisSol.isFinite() || it.soldCostBasisSol <= 0.0 ||
                    !it.grossProceedsSol.isFinite() || it.grossProceedsSol < 0.0 ||
                    !it.feeSol.isFinite() || it.feeSol < 0.0 } ||
            priorSells.map { it.economicEventId }.toSet().size != priorSells.size ||
            priorSells.map { it.partialSequence }.toSet().size != priorSells.size) return null
        val journaledRaw = priorSells.fold(BigInteger.ZERO) { a, b -> a + b.canonicalConsumedRaw }
        if (journaledRaw + openRaw != pos.originalQtyRaw ||
            !close(priorSells.sumOf { it.soldCostBasisSol } + openBasis, pos.soldCostBasisSol)) return null
        val gross = pos.realizedProceedsSol - priorSells.sumOf { it.grossProceedsSol }
        // Canonical position fees carry BOTH entry and exit fees.
        val fees = pos.feesSol - buys.sumOf { it.feeSol } - priorSells.sumOf { it.feeSol }
        if (!gross.isFinite() || !fees.isFinite() || gross < -1e-8 || fees < -1e-8 || fees > gross + 1e-8) return null
        return Residual(gross.coerceAtLeast(0.0), fees.coerceAtLeast(0.0).coerceAtMost(gross.coerceAtLeast(0.0)))
    }
}
