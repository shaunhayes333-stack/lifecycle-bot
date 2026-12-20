package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade

/** Resolves immutable journal basis before any already-shrunk host remainder. */
object JournalEntryCostBasis9643 {
    private fun sellLike(t: Trade): Boolean =
        t.side.equals("SELL", true) || t.side.equals("PARTIAL_SELL", true)

    fun carriesExactSlice(t: Trade): Boolean = sellLike(t) &&
        ((t.entryCostSol.isFinite() && t.entryCostSol > 0.0) ||
            (t.soldCostBasisSol.isFinite() && t.soldCostBasisSol > 0.0))

    fun resolve(t: Trade, hostPositionCostSol: Double): Double = when {
        sellLike(t) && t.entryCostSol.isFinite() && t.entryCostSol > 0.0 -> t.entryCostSol
        sellLike(t) && t.soldCostBasisSol.isFinite() && t.soldCostBasisSol > 0.0 -> t.soldCostBasisSol
        hostPositionCostSol.isFinite() && hostPositionCostSol > 0.0 -> hostPositionCostSol
        t.side.equals("BUY", true) -> t.sol
        else -> t.entryCostSol
    }
}
