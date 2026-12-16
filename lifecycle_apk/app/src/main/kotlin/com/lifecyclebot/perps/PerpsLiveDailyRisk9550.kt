package com.lifecyclebot.perps

/** A UTC-day book for entry risk only; paper activity and UI history resets cannot mutate it. */
internal class PerpsLiveDailyRisk9550(initial: Snapshot) {
    data class Snapshot(val day: Long, val opens: Int = 0, val realizedBps: Long = 0L, val legacyUnattributed: Boolean = false)

    private var state = initial
    private fun roll(day: Long) { if (day > state.day) state = Snapshot(day) }

    @Synchronized fun snapshot(day: Long): Snapshot { roll(day); return state }
    @Synchronized fun opened(day: Long, isPaper: Boolean): Snapshot {
        roll(day)
        if (!isPaper) state = state.copy(opens = state.opens + 1)
        return state
    }
    @Synchronized fun rolledBack(day: Long, openedDay: Long, isPaper: Boolean): Snapshot {
        roll(day)
        if (!isPaper && openedDay == state.day) state = state.copy(opens = (state.opens - 1).coerceAtLeast(0))
        return state
    }
    @Synchronized fun closed(day: Long, isPaper: Boolean, canonicalNetBps: Long): Snapshot {
        roll(day)
        if (!isPaper) state = state.copy(realizedBps = state.realizedBps + canonicalNetBps)
        return state
    }

    companion object {
        fun refusal(s: Snapshot, liveBalanceBps: Long, maxTrades: Int?, maxLossPct: Double): String? = when {
            s.legacyUnattributed -> "LEGACY_DAILY_RISK_UNATTRIBUTED"
            maxTrades != null && s.opens >= maxTrades -> "DAILY_TRADE_LIMIT"
            liveBalanceBps > 0 && s.realizedBps.toDouble() / liveBalanceBps * 100 <= -maxLossPct -> "DAILY_LOSS_LIMIT"
            else -> null
        }
    }
}


/** Existing scanner caps shared by every admission source, without importing scanner-only score rules. */
internal object PerpsEntryBookRiskA09 {
    private const val PAPER_POSITION_LIMIT = 30
    private const val LIVE_DAILY_OPEN_LIMIT = 30

    fun refusal(isPaper: Boolean, paperCount: () -> Int, liveRefusal: (Int) -> String?): String? =
        if (isPaper) {
            if (paperCount() >= PAPER_POSITION_LIMIT) "PAPER_POSITION_LIMIT" else null
        } else liveRefusal(LIVE_DAILY_OPEN_LIMIT)
}
