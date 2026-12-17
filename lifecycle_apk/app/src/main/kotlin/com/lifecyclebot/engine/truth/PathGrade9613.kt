package com.lifecyclebot.engine.truth

/**
 * V5.0.9613 (R180) — a path-aware, uncapped grade for a coin's one-hour window, beside the frozen endpoint receipt.
 *
 * FrozenEdgeTarget9043 grades the endpoint of the window (SAMPLED_ENDPOINT_ONLY), floors a coin at the stop whether or not the path
 * touched it, and caps a win at +400 %. On the 17 Dec export 72 of 163 coins that ran +100 % carried a label at or below zero and
 * the +800 % coins were capped at +400 %. This grade uses the window's peak and low as well, so a runner reads as a runner.
 * The order of the peak and the low inside the window is not recorded, so both orders are bounded; the pessimistic bound assumes the
 * stop came first whenever the low reached it. It never replaces the frozen receipt, so no golden result moves.
 */
object PathGrade9613 {
    const val STOP_PCT_9613 = 15.0
    const val HALF_AT_PCT_9613 = 50.0

    /**
     * Pure (R181). The window's low sits above the decision price, or the decision cap was never read: the reference price is stale or
     * unread, so the coin's run is measured from the wrong baseline. Such a row is listed per token and is never counted as a win or a runner.
     */
    fun isStaleReference9613(lowPct: Double, decisionCapUsd: Double): Boolean =
        !lowPct.isFinite() || lowPct > 0.0 || !decisionCapUsd.isFinite() || decisionCapUsd <= 0.0

    data class Grade9613(val pessimistic: Double, val optimistic: Double, val stopHit: Boolean)

    /** Pure. Percentages are of the entry price; [costPct] is the round-trip cost already measured for the row. Null when any input is unread. */
    fun grade9613(peakPct: Double, minPct: Double, endGrossPct: Double, costPct: Double,
                  stopPct: Double = STOP_PCT_9613, halfAtPct: Double = HALF_AT_PCT_9613): Grade9613? {
        if (!peakPct.isFinite() || !minPct.isFinite() || !endGrossPct.isFinite() || !costPct.isFinite() || stopPct <= 0.0) return null
        val hit = minPct <= -stopPct
        val ran = peakPct >= halfAtPct
        val pess = if (hit) -stopPct - costPct else (if (ran) 0.5 * halfAtPct + 0.5 * endGrossPct else endGrossPct) - costPct
        val opt = when {
            ran -> 0.5 * halfAtPct + 0.5 * maxOf(endGrossPct, 0.0) - costPct
            hit -> -stopPct - costPct
            else -> endGrossPct - costPct
        }
        return Grade9613(pess, opt, hit)
    }
}
