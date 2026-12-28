package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ProfitReturn9465

/**
 * A bank spends its one quarter. On a later verified double by the remaining
 * quantity, the existing peak drawdown curve can tighten the regular floor.
 * No sale intent is retained. The normal checkpoint owns any earned level.
 */
internal class BankedRunnerFloor {
    private class Bank(val row: C.Position, val epoch: Long)
    private val banks = object : LinkedHashMap<String, Bank>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bank>?) = size > 512
    }

    /** The same immutable canonical row must still be current when the new high is quoted. */
    fun confirm(reason: String, slice: CanonicalPartialReceipt8527?, row: C.Position?) {
        if (slice == null || row == null || !reason.startsWith(RunnerBank9499.PREFIX) ||
            row.lifecycle != C.Lifecycle.PARTIALLY_CLOSED || row.mode != "live" || row.quarantineReason.isNotBlank() ||
            slice.terminal || slice.preRaw != slice.originalRaw || slice.consumedRaw != slice.originalRaw.shiftRight(2) ||
            slice.remainingRaw != row.remainingQtyRaw || !slice.belongsToHistory8527(row) ||
            slice.soldCostSol != row.soldCostBasisSol || slice.grossProceedsSol != row.realizedProceedsSol ||
            !slice.realizedPnlSol.isFinite() || slice.realizedPnlSol <= 0.0 ||
            !row.feesSol.isFinite() || row.feesSol < 0.0 || !row.realizedProceedsSol.isFinite() ||
            row.realizedProceedsSol <= row.soldCostBasisSol + row.feesSol) return
        val proof = reason.removePrefix(RunnerBank9499.PREFIX)
        val trigger = proof.substringBefore('_').toLongOrNull() ?: return
        val epoch = proof.substringAfter('_', "").toLongOrNull() ?: return
        if (epoch <= 0L || row.openedAtMs <= 0L || trigger !in row.openedAtMs..row.lastMutationMs) return
        synchronized(banks) { banks[row.positionId] = Bank(row, epoch) }
    }

    fun level(p: ProfitReturn9465, now: Long, row: C.Position?): Double? {
        if (row == null || p.returnBasis != ExitReturnBasis9465.NET_SOL_ON_COST ||
            !p.pnlPct.isFinite() || p.pnlPct < LifecycleHold8065.PROMOTE_PCT || p.pnlPct != p.peakPct ||
            p.markAtMs <= row.lastMutationMs || !ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) return null   // V5.0.9847 (R309)
        val bank = synchronized(banks) { banks[row.positionId] } ?: return null
        if (bank.row !== row || !p.comparisonKey.startsWith("${row.mint}|${row.positionId}|") ||
            p.comparisonKey.substringAfterLast('|').toLongOrNull() != bank.epoch) return null
        val q = p.heldQuote ?: return null
        if (q.observedAtMs != p.markAtMs || !HeldExitQuote8189.bound9496(q, row.mint, row)) return null
        return PeakDrawdownLock.lockPrice(p.pnlPct)
    }
}
