package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9593 §THE_NEXT_WIN_TRIES_TO_COVER_THE_LAST_LOSS — owner, 17 Dec: "I want a mechanism that tries to cover the last
 * bot's loss by the bot's next win if possible."
 *
 * The bot's last automatic LIVE losing close leaves a debt in SOL. On the next open LIVE position, once its own net
 * return has peaked clear of the level that repays that debt on its own cost, the existing profit floor (LiveProfitLock9499)
 * is not allowed to sit below that level. A later winning close reduces the debt by what it banked.
 *
 * It only ever raises the floor the profit lock already keeps: no size change, no new order, no change to the loss stop,
 * the rungs or any gate, and no cap on a win (above the floor the position rides as before). "If possible": a debt that
 * would need more than 40 % on the position's cost sets no level, and nothing happens until the position is clear of it.
 * A manual close is the owner's, not the bot's, and does not move the debt. The debt is not persisted across a restart.
 */
object LossRecovery9593 {
    private const val MAX_TARGET_PCT_9593 = 40.0
    private const val BUFFER_MIN_PTS_9593 = 3.0
    private const val BUFFER_FRAC_9593 = 0.25
    @Volatile private var debtSol = 0.0
    private val losses = AtomicLong(0L)
    private val repaid = AtomicLong(0L)
    private val raised = AtomicLong(0L)

    /** Pure: the debt after a close of [netSol]: a loss replaces it (the LAST loss), a win pays it down, never below zero. */
    fun debtAfter9593(debt: Double, netSol: Double): Double = when {
        !netSol.isFinite() -> debt
        netSol < 0.0 -> -netSol
        netSol > 0.0 -> (debt - netSol).coerceAtLeast(0.0)
        else -> debt
    }

    /** Pure: the net return (% of [costSol]) that repays [debt], or NaN when there is none or it is out of reach. */
    fun targetPct9593(debt: Double, costSol: Double): Double {
        if (!(debt.isFinite() && debt > 0.0 && costSol.isFinite() && costSol > 0.0)) return Double.NaN
        val t = debt / costSol * 100.0
        return if (t.isFinite() && t > 0.0 && t <= MAX_TARGET_PCT_9593) t else Double.NaN
    }

    /** Pure: [candidate] floor, raised to [targetPct] once [peakPct] is clear of it by 3 points or a quarter of it. Never lowered. */
    fun floor9593(candidate: Double, peakPct: Double, targetPct: Double): Double {
        if (!(targetPct.isFinite() && targetPct > 0.0 && peakPct.isFinite())) return candidate
        if (peakPct < targetPct + maxOf(BUFFER_MIN_PTS_9593, BUFFER_FRAC_9593 * targetPct)) return candidate
        return if (candidate.isFinite()) maxOf(candidate, targetPct) else targetPct
    }

    private val shadowWouldRaise9650 = AtomicLong(0L)

    /**
     * LiveProfitLock9499.offer: V5.0.9650 separates portfolio-level loss accounting from individual
     * position trailing protection (21 Dec directive §23). A prior unrelated losing close must never
     * alter another token's profit floor; what the old cross-token rule would have raised is counted
     * as shadow telemetry only.
     */
    fun floorFor9593(candidate: Double, peakPct: Double, costSol: Double): Double {
        val shadow = floor9593(candidate, peakPct, targetPct9593(debtSol, costSol))
        if (shadow.isFinite() && !(candidate.isFinite() && candidate >= shadow)) {
            shadowWouldRaise9650.incrementAndGet()
        }
        return candidate
    }

    /** CanonicalFinalizedTradeBus6464: a terminal automatic LIVE close moves the portfolio loss-tracking ledger. */
    fun onClose9593(env: CanonicalFinalizedTradeBus6464.Envelope) {
        if (!env.terminal || !env.mode.equals("live", true) || !env.realizedPnlSol.isFinite()) return
        if (env.exitReason.contains("MANUAL", true)) return
        val before = debtSol
        val after = debtAfter9593(before, env.realizedPnlSol)
        debtSol = after
        if (env.realizedPnlSol < 0.0) losses.incrementAndGet() else if (before > 0.0 && after < before) repaid.incrementAndGet()
        try { ForensicLogger.lifecycle("LOSS_RECOVERY_9593", "mint=${env.mint} netSol=${env.realizedPnlSol} debtBefore=$before debtAfter=$after mode=shadow_accounting_only_9650") } catch (_: Throwable) {}
    }

    /** DiagnosisBrief8438. */
    fun line9593(): String = "lossRecovery9593[debtSol=${"%.6f".format(debtSol)} lossesSet=${losses.get()} winsPaidDown=${repaid.get()} floorsRaised=${raised.get()} shadowWouldRaise9650=${shadowWouldRaise9650.get()} " +
        "rule=account loss recovery is tracked for portfolio accounting/research only; individual position profit floors are never raised by another token's loss (9650)]"

    internal fun resetForTest() { debtSol = 0.0; losses.set(0L); repaid.set(0L); raised.set(0L); shadowWouldRaise9650.set(0L) }
    internal fun debtForTest(): Double = debtSol
    internal fun shadowWouldRaiseForTest9650(): Long = shadowWouldRaise9650.get()
}
