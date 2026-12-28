package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Trade

/**
 * Attributable sell-event statistics over the retained journal frame.
 * Never imply that this bounded sample is device lifetime or wallet cash.
 */
data class RetainedStrategyStats9865(
    val totalSells: Int,
    val totalWins: Int,
    val totalLosses: Int,
    val realizedPnlSol: Double,
) {
    val winRate: Double
        get() {
            val decisive = totalWins + totalLosses
            return if (decisive > 0) totalWins * 100.0 / decisive else 0.0
        }
    companion object {
        val EMPTY = RetainedStrategyStats9865(0, 0, 0, 0.0)

        fun summarize(
            rows: List<Trade>, cutoffMs: Long,
            valid: (Trade) -> Boolean, isWin: (Trade) -> Boolean, isLoss: (Trade) -> Boolean,
        ): RetainedStrategyStats9865 {
            var sells = 0
            var wins = 0
            var losses = 0
            var pnl = 0.0
            // Caller supplies the full-frame provenance filter *before* applying
            // the timestamp cutoff; a later historical correction invalidates
            // an earlier baseline row instead of being counted as a new trade.
            for (row in rows) {
                if (!row.side.equals("SELL", true) && !row.side.equals("PARTIAL_SELL", true)) continue
                if (row.ts > cutoffMs || AccountingCorrection9865.isCorrection(row) || !valid(row)) continue
                sells++
                when {
                    isWin(row) -> wins++
                    isLoss(row) -> losses++
                }
                pnl += row.netPnlSol.takeIf { it != 0.0 } ?: row.pnlSol
            }
            return RetainedStrategyStats9865(sells, wins, losses, pnl)
        }
    }
}
