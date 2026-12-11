package com.lifecyclebot.ui

/**
 * V5.0.9447 — the coin card's five-minute volume, holders and buy pressure read as what they are (owner, 12 Dec 02:50:
 * "we are reading data totally wrong"; his BCAT card showed 5m VOL $0 beside $222 traded, BUY% 20 beside a bar of 50).
 */
object ChartVolume9447 {
    private const val FIVE_MIN_MS = 5L * 60_000L

    /**
     * Pure: the coin's five-minute USD volume: the pair's own volume.m5 when the bot holds it; else the observed interval
     * volumes (Candle.periodVolumeUsd8521) of the candles that closed in the last five minutes; else null (unknown).
     */
    fun fiveMinuteUsd9447(pairM5: Double?, candles: List<Pair<Long, Double?>>, nowMs: Long): Double? {
        if (pairM5 != null && pairM5.isFinite() && pairM5 >= 0.0) return pairM5
        val seen = candles.filter { it.first > nowMs - FIVE_MIN_MS }.mapNotNull { it.second?.takeIf { v -> v.isFinite() && v >= 0.0 } }
        return if (seen.isEmpty()) null else seen.sum()
    }

    /** Pure: the most recent non-zero holder count in [counts] (oldest first); 0 when none carried one. */
    fun lastHolders9447(counts: List<Int>): Int = counts.lastOrNull { it > 0 } ?: 0

    /** Pure: the buy pressure as text: "—" when never read; the hour's stand-in marked "1h". */
    fun pressureText9447(pct: Double, source: String?, observedAtMs: Long): String = when {
        source == null && observedAtMs <= 0L -> "—"
        !pct.isFinite() -> "—"
        source != null && source.contains("H1") -> "${pct.toInt()}% 1h"
        else -> "${pct.toInt()}%"
    }
}
