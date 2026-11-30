package com.lifecyclebot.engine.truth

/**
 * V5.0.7948 — when a shadow-book position closes.
 *
 * 5.0.7947: shadow book 9 opens, 0 closes. Executor.checkShadowPositions skipped
 * every position whose token was no longer in the loop's token states or had no
 * loop price, and its 30-minute timeout was checked only AFTER a price was found.
 * The shadow book opens on refusals (security guard, exposure cap) — exactly the
 * tokens that leave the watchlist — so those positions never priced, never timed
 * out, and were lost unclosed at the next restart (the book is in memory and the
 * sessions run ~24 minutes, shorter than the old timeout).
 *
 * Now: the mark falls back to the forward label's chain (registry, off-watch
 * batch), the timeout fires on the last observed mark when nothing prices the
 * token now, and the timeout is 15 minutes so a session closes what it opens.
 */
object ShadowBookExit7948 {
    /**
     * V5.0.9123 §THE_SHADOW_EXITS_LIKE_LIVE — owner (standing): the shadow trader is meant to be exactly the live trader in
     * every form and function. It opens on the live trader's own attempts, but it exited on its own three rules (a fixed
     * config stop, +50 % take-profit, a 15-minute timeout), so most of its 65 closes on the 17:08 capture were timeouts
     * and its 7 % win rate measured those rules, not the picks. A position of a doctrine lane (RunnerDoctrine8584.rides8584:
     * the meme lanes live rides) now exits as live does: the lane's own stop (FieldManual7715.laneStopPct8392), the doctrine
     * line once the peak reaches the trail arm (RunnerDoctrine8584.lineWithStop8719 at TRAIL_ARM_PEAK_PCT_8630), no
     * take-profit cap, and the time exit only on a position that never reached +50 % (the doctrine holds the clock above
     * it, as live does), at [TIMEOUT_DOCTRINE_MIN_9123]. Other lanes keep [exitReason7948] unchanged.
     */
    internal const val TIMEOUT_DOCTRINE_MIN_9123 = 60L

    /** Pure: the live-shaped exit of a [lane] position at [pnlPct] with peak [peakPct] after [holdMin]; [laneStopPct] NaN = the config stop. */
    fun liveExitReason9123(lane: String, pnlPct: Double?, peakPct: Double, holdMin: Long, stopLossPct: Double, laneStopPct: Double,
                           doctrine: Boolean): String? {
        if (!doctrine) return exitReason7948(pnlPct, holdMin, stopLossPct)
        val stop = if (laneStopPct.isFinite() && laneStopPct > 0.0) laneStopPct else stopLossPct
        val peak = listOfNotNull(peakPct.takeIf { it.isFinite() }, pnlPct?.takeIf { it.isFinite() }).maxOrNull() ?: 0.0
        if (pnlPct != null && pnlPct.isFinite()) {
            if (stop > 0.0 && pnlPct <= -stop) return "lane_stop_9123"
            if (peak >= com.lifecyclebot.engine.RunnerDoctrine8584.TRAIL_ARM_PEAK_PCT_8630) {
                val line = (com.lifecyclebot.engine.RunnerDoctrine8584.lineWithStop8719(1.0 + peak / 100.0, stop) - 1.0) * 100.0
                if (pnlPct <= line) return "doctrine_trail_9123"
            }
        }
        if (peak < 50.0 && holdMin >= TIMEOUT_DOCTRINE_MIN_9123) return "timeout_${TIMEOUT_DOCTRINE_MIN_9123}min_9123"
        return null
    }

    const val TIMEOUT_MIN_7948 = 15L
    const val TAKE_PROFIT_PCT_7948 = 50.0

    /**
     * Pure: the exit reason for a shadow position, or null to keep holding.
     * [pnlPct] is null when there is no mark at all (neither now nor last seen);
     * then only the timeout can close it — and only with a mark to book at,
     * which the caller supplies (no mark at the timeout: dropped as lost).
     */
    fun exitReason7948(pnlPct: Double?, holdMin: Long, stopLossPct: Double): String? = when {
        pnlPct != null && pnlPct.isFinite() && stopLossPct > 0.0 && pnlPct <= -stopLossPct -> "stop_loss"
        pnlPct != null && pnlPct.isFinite() && pnlPct >= TAKE_PROFIT_PCT_7948 -> "take_profit"
        holdMin >= TIMEOUT_MIN_7948 -> "timeout_${TIMEOUT_MIN_7948}min"
        else -> null
    }
}
