package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.LiveMaturityAuthority
import com.lifecyclebot.engine.RuntimeModeAuthority
import com.lifecyclebot.engine.TradeHistoryStore
import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.scanner.CandidateSnapshot

/** Graduated drawdown sizing. LIVE reads its own book; PAPER retains its existing exploration policy. */
object DrawdownCircuitAI {
    private const val TAG = "DDCircuit"
    private const val WINDOW_MS = 4L * 3600_000L
    private const val JOURNAL_CIRCUIT_TTL_MS = 5_000L
    // The numerical floor is unchanged. LIVE maturity is canonical terminal positions, not PAPER rows or ladder rungs.
    private const val DD_CIRCUIT_BOOTSTRAP_LIFETIME = 5000
    private const val DD_CIRCUIT_BOOTSTRAP_AGG_FLOOR = 0.70
    private val brain = com.lifecyclebot.engine.LayerBrain.register("DrawdownCircuitAI", nFeatures = 2)
    private val circuit = DrawdownMode9305(
        readSells = { TradeHistoryStore.getAllSells() },
        readPaperLifetime = { TradeHistoryStore.getStrategyRetainedStats9865().totalSells },
        readLiveTerminalCloses = { LiveMaturityAuthority.liveTerminalCloseCount() },
        journalRevision = { TradeHistoryStore.journalRevision7343() },
        windowMs = WINDOW_MS, cacheMs = JOURNAL_CIRCUIT_TTL_MS,
    )

    fun recordBalance(balanceSol: Double, paper: Boolean = RuntimeModeAuthority.isPaper()) {
        val update = circuit.recordBalance(balanceSol, paper) ?: return
        if (update.changed) {
            ErrorLogger.info(TAG, "📉 ${if (paper) "PAPER" else "LIVE"} 4h DD=${"%.1f".format(update.drawdownPct)}%% → aggression=${"%.2f".format(update.aggression)}" +
                if (update.bootstrapFloor > 0) " (bootstrap floor ${"%.2f".format(update.bootstrapFloor)})" else "")
        }
    }

    internal fun aggression9305(read: DrawdownMode9305.Read): Double {
        val balanceAgg = read.balanceAggression
        val journalAgg = read.journal?.aggression ?: 1.0
        val combined = minOf(balanceAgg, journalAgg).coerceIn(0.0, 1.0)
        val lifetimeCloses = read.maturityCloses ?: Int.MAX_VALUE
        return if (lifetimeCloses < DD_CIRCUIT_BOOTSTRAP_LIFETIME) {
            combined.coerceAtLeast(DD_CIRCUIT_BOOTSTRAP_AGG_FLOOR)
        } else combined
    }

    internal fun maturityFeature9305(read: DrawdownMode9305.Read): Double = read.maturityCloses?.let {
        (it.toDouble() / DD_CIRCUIT_BOOTSTRAP_LIFETIME).coerceIn(0.0, 1.0)
    } ?: 0.5

    /** Capture authoritative mode once; journal, balance and maturity use that same mode. */
    fun getAggression(): Double = aggression9305(circuit.read(RuntimeModeAuthority.isPaper()))

    fun diagnosticLine(): String = circuit.read(RuntimeModeAuthority.isPaper()).diagnosticLine()

    fun score(candidate: CandidateSnapshot, @Suppress("UNUSED_PARAMETER") ctx: TradingContext): ScoreComponent {
        val read = circuit.read(RuntimeModeAuthority.isPaper())
        val agg = aggression9305(read)
        // V5.9.208: retain every score threshold and penalty.
        val value = when {
            agg >= 0.95 -> 0
            agg >= 0.70 -> -4
            agg >= 0.40 -> -10
            else -> -20
        }
        val feats = doubleArrayOf(agg.coerceIn(0.0, 1.0), maturityFeature9305(read))
        val biased = brain.applyBias(value.toDouble(), feats).toInt()
        try { brain.stamp(candidate.mint, feats) } catch (_: Throwable) {}
        return ScoreComponent("DrawdownCircuitAI", biased,
            "📉 aggression=${"%.2f".format(agg)} (gate=$biased; ${read.diagnosticLine()})")
    }
}
