package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector

/**
 * Keeps a profit-floor decision on one causal epoch after a partial sale.
 * Hard stops and catastrophic exits do not call this authority.
 */
object PostPartialProfitLockFreshness9643 {
    private val reportedMutation = java.util.concurrent.ConcurrentHashMap<String, Long>()

    internal fun ready9643(
        partialSoldPct: Double,
        soldCostBasisSol: Double,
        markObservedAtMs: Long,
        canonicalMutationAtMs: Long,
    ): Boolean {
        if (!partialSoldPct.isFinite() || partialSoldPct <= 0.0) return true
        return soldCostBasisSol.isFinite() && soldCostBasisSol > 0.0 &&
            markObservedAtMs > canonicalMutationAtMs
    }

    fun ready(ts: TokenState): Boolean {
        val host = ts.position
        if (!host.partialSoldPct.isFinite() || host.partialSoldPct <= 0.0) return true
        val canonical = host.positionId.takeIf { it.isNotBlank() }
            ?.let { CanonicalPositionAuthority6441.getPosition(it) }
        val ready = canonical != null && canonical.mint == ts.mint && ready9643(
            partialSoldPct = host.partialSoldPct,
            soldCostBasisSol = canonical.soldCostBasisSol,
            markObservedAtMs = ts.lastPriceUpdate,
            canonicalMutationAtMs = canonical.lastMutationMs,
        )
        if (!ready) {
            try { PipelineHealthCollector.labelInc("PROFIT_LOCK_POST_PARTIAL_MARK_WAIT_9643") } catch (_: Throwable) {}
            // The held-hot loop can revisit the same stale mark many times.  Keep the
            // counter exact, but allocate the forensic detail once per partial mutation.
            val mutation = canonical?.lastMutationMs ?: 0L
            if (reportedMutation.size > 256) reportedMutation.clear()
            val firstForMutation = host.positionId.isNotBlank() &&
                reportedMutation.put(host.positionId, mutation) != mutation
            if (firstForMutation) try {
                ForensicLogger.lifecycle(
                    "PROFIT_LOCK_POST_PARTIAL_MARK_WAIT_9643",
                    "mint=${ts.mint.take(10)} positionId=${host.positionId.take(32)} partial=${host.partialSoldPct} " +
                        "markAt=${ts.lastPriceUpdate} mutationAt=$mutation action=defer_profit_lock_hard_stops_unchanged",
                )
            } catch (_: Throwable) {}
        }
        return ready
    }
}
