package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9184 §A_HOLDING_THAT_IS_GONE_IS_A_LOSS_BOOKED — 2 Dec, 5.0.9181: Warren (7Ex6FtFM, MOONSHOT) was bought 10:42:14 for
 * 0.045928 SOL; at 11:26 its sell quote read 1.028e-13 (liquidity 0, LATCHED_CATASTROPHE) and the tracker had lost it
 * (STALE_RECOVERY_UNPROVEN). The balance poller then saw two complete wallet snapshots without the mint and the 7736 path
 * quarantined the canonical row ("no invented sale"): BALANCE_PROOF_ABSENT_COMPLETE_ZERO_READ_7733 1,
 * ZERO_CONFIRMED_NO_TRACKER_ROW_QUARANTINED_7736 1, CANONICAL_POSITION_QUARANTINED_6441 1. No terminal close was published,
 * so the 12:06 report carried money9040 UNRECONCILED -0.0465 SOL, the owner's trade export (12:49) has Warren's BUY and no
 * SELL, and every reader of the live closes (the money lines, the lane closes) never saw the -100 %.
 *
 * 6389 S1 already names WALLET_ZERO_RECONCILED a legal source of a canonical realised close, and 6387 names the reason
 * (CLOSED_BALANCE_ZERO_UNATTRIBUTED). The quarantine is unchanged and no sale is invented: the terminal published here
 * carries proceeds 0 for what was still held, the position's own realised part for what it had sold, and is excluded
 * from the bus's learning consumers (the hour's research rows already carry the coin's own path). A position whose
 * whole-position terminal is already on the bus is not booked twice (CanonicalFinalizedTradeBus6464, one per position).
 */
object ZeroUnattributed9184 {
    const val PROOF_9184 = "LIVE_ZERO_UNATTRIBUTED_9184"
    const val EXCLUDED_9184 = "ZERO_UNATTRIBUTED_9184"
    private val booked = AtomicLong(0L)
    private val bookedSol = java.util.concurrent.atomic.AtomicReference(0.0)
    private val refused = AtomicLong(0L)

    /** Pure: the realised SOL of a position whose remaining holding is gone for nothing. */
    fun realisedSol9184(entryCostSol: Double, soldCostBasisSol: Double, realizedPnlSol: Double): Double {
        if (!entryCostSol.isFinite() || entryCostSol <= 0.0) return Double.NaN
        val sold = if (soldCostBasisSol.isFinite()) soldCostBasisSol.coerceIn(0.0, entryCostSol) else 0.0
        val done = if (realizedPnlSol.isFinite()) realizedPnlSol else 0.0
        return done - (entryCostSol - sold)
    }

    /** Pure: the terminal for [p] closed at [nowMs], or null when it is not a funded LIVE holding. */
    fun envelope9184(p: CanonicalPositionAuthority6441.Position, nowMs: Long): CanonicalFinalizedTradeBus6464.Envelope? {
        if (!p.mode.equals("live", ignoreCase = true) || p.remainingQtyRaw.signum() <= 0) return null
        val sol = realisedSol9184(p.entryCostSol, p.soldCostBasisSol, p.realizedPnlSol)
        if (!sol.isFinite()) return null
        return CanonicalFinalizedTradeBus6464.Envelope(
            tradeId = "ZERO9184:${p.positionId}", atMs = nowMs, realizedPnlSol = sol,
            realizedReturnPct = 100.0 * sol / p.entryCostSol, mint = p.mint, lane = p.lane, positionId = p.positionId,
            mode = p.mode, proofState = PROOF_9184, holdingTimeMs = (nowMs - p.openedAtMs).coerceAtLeast(0L),
            terminal = true, learningEligible = false, learningEligibilityReason = EXCLUDED_9184,
            exitReason = ReconcilerZeroProof6387.UNATTRIBUTED_CLOSE_REASON,
        )
    }

    /** BotService's 7736 path, after the quarantine: book each funded LIVE row's loss once. */
    fun book9184(rows: List<CanonicalPositionAuthority6441.Position>, symbol: String, nowMs: Long = System.currentTimeMillis()) {
        for (p in rows) {
            val env = try { envelope9184(p, nowMs) } catch (_: Throwable) { null } ?: continue
            try { CanonicalFinalizedTradeBus6464.excludeForAllCanonicalConsumers7097(env.tradeId, EXCLUDED_9184) } catch (_: Throwable) {}
            val ok = try { CanonicalFinalizedTradeBus6464.publish(env) } catch (_: Throwable) { false }
            if (ok) {
                booked.incrementAndGet()
                bookedSol.accumulateAndGet(env.realizedPnlSol) { a, b -> a + b }
            } else refused.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc(if (ok) "ZERO_UNATTRIBUTED_BOOKED_9184" else "ZERO_UNATTRIBUTED_NOT_BOOKED_9184")
                ForensicLogger.lifecycle("ZERO_UNATTRIBUTED_9184",
                    "positionId=${p.positionId.take(24)} mint=${p.mint.take(10)} symbol=$symbol lane=${p.lane} " +
                        "cost=${"%.6f".format(p.entryCostSol)} realisedSol=${"%.6f".format(env.realizedPnlSol)} booked=$ok " +
                        "action=terminal_proceeds_0_no_sale_invented")
            } catch (_: Throwable) {}
        }
    }

    fun line9184(): String = "zeroUnattributed9184[booked=${booked.get()} sol=${"%.4f".format(bookedSol.get())} notBooked=${refused.get()} " +
        "rule=a LIVE holding proven gone (two complete wallet reads without the mint, no tracker row) with no sale of ours is a close at proceeds 0]"
}
