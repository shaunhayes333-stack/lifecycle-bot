package com.lifecyclebot.engine.truth

/**
 * V5.0.9587 — HOW LONG A COIN'S OWN MARKS MAY BE APART BEFORE ITS EXIT IS "NOT RUNNING". Pure.
 *
 * Owner, 17 Dec: "Stops cutting coins that then ran" (priority list); "we need to allow pins to be held long term".
 * CoinExit9452 holds every other ordinary exit only while its own mark loop saw a price inside RUNNING_MS_9456 (15 s).
 * The 17 Dec journal (5.0.9582): a PumpSwap pool coin is marked every 15-16 s (WEIGHTS 33/48/64/80 s, Matrioshka, DMR,
 * JOB, yVbdSW4R: largest gaps 15-19 s), so the exit read "not running" between two ordinary marks
 * (notRunningReleased9456=241 in a 646 s capture) and the exits it replaced sold: WEIGHTS (EXPRESS) by
 * STRUCTURE_STOP_7739_BASE_BREAKOUT_-4PCT at -6.67 % on a position that had never marked above -4.6 %, then +145 % in
 * the hour; 2nZNHm3L by THESIS_TIME_STOP_7739, DOOMSDAY by DEAD_MONEY_CULL_7388, HODL by TREASURY_TRAILING_STOP_SWEEP,
 * yVbdSW4R by FALLBACK_SHITCOIN_TIME_EXIT.
 *
 * The window is the coin's own: [K_9587] x the median gap between its last observed marks, never under the 15 s it was
 * and never over [MAX_MS_9587]; [UNKNOWN_MS_9587] until three gaps exist. A coin whose marks stop for longer is released
 * to the other exits exactly as before. Integrity, catastrophe, manual and latched protective stops never wait on this.
 */
object MarkCadence9587 {
    const val MIN_MS_9587 = 15_000L
    const val MAX_MS_9587 = 120_000L
    const val UNKNOWN_MS_9587 = 45_000L
    private const val K_9587 = 4L
    const val GAPS_9587 = 8
    private const val MIN_GAPS_9587 = 3

    /** The window from the last [n] gaps (ms) held in [gaps]; [scratch] (same size) is overwritten, nothing is allocated. */
    fun windowMs9587(gaps: LongArray, n: Int, scratch: LongArray): Long {
        val c = minOf(n, gaps.size, scratch.size)
        if (c < MIN_GAPS_9587) return UNKNOWN_MS_9587
        var m = 0
        for (i in 0 until c) { val g = gaps[i]; if (g > 0L) scratch[m++] = g }
        if (m < MIN_GAPS_9587) return UNKNOWN_MS_9587
        java.util.Arrays.sort(scratch, 0, m)
        val med = if (m % 2 == 1) scratch[m / 2] else (scratch[m / 2 - 1] + scratch[m / 2]) / 2L
        return (K_9587 * med).coerceIn(MIN_MS_9587, MAX_MS_9587)
    }
}
