package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState

/**
 * V5.0.9727 §A_BASE_STARTS_A_NEW_MOVE — repair order P1-02: "distinguish exhausted pumps from healthy consolidation ...
 * recognise valid base formation"; "historical price appreciation must not become a permanent refusal". StrategyMove8153.remaining8529
 * subtracts the run from the HOUR's low, so a coin that ran, then traded sideways for a quarter of an hour, was still
 * "spent" by a run it had already digested. A coin that has traded in at least [BASE_MIN_MINUTES_9727] of its last 15
 * minutes with its high no more than [BASE_MAX_RANGE_9727] times its low has built a base: what it does next is a new move,
 * and the run into the base is not taken off it. Read coin by coin at the refusal, on the coins' own minute candles (22-24
 * Dec, 38 readable refusals): based 8SvRb9 +36 %, E5Crvr +151 %, HoYZYZ +29 %, 8WEWaT +93 %, 32xwe7 +260 % first reached +25 %
 * before -20 %; based AqiLGo and Aa64Ln did not. Coins without a base (mostly their first vertical minutes): 10 of 31, and
 * they keep the cut. Seven coins is a small sample; the chart, life, safety, flow and cost reads all still judge the coin.
 * [bars]: the coin's real marks, any order, read where they are.
 */
object TokenBase9727 {
    fun basedOnBars9727(bars: List<Candle>, priceUsd: Double, nowMs: Long): Boolean {
        val base = Base9727(priceUsd, nowMs)
        for (i in bars.indices) base.add(bars[i])
        return base.high() != null
    }

    /** One pass over a coin's marks, kept in place: the lowest, the highest and the minutes that traded. */
    private class Base9727(private val priceUsd: Double, private val nowMs: Long) {
        private var lo = priceUsd
        private var hi = priceUsd
        private var minutesSeen = 0L   // one bit per minute back from now; the window holds at most sixteen
        fun add(b: Candle) {
            val atMs = b.ts
            val low = minOf(b.lowUsd.takeIf { it > 0.0 } ?: b.priceUsd, b.priceUsd)
            val high = maxOf(b.highUsd, b.priceUsd)
            if (nowMs - atMs !in 0L..BASE_WINDOW_MS_9727 || !low.isFinite() || !high.isFinite() || low <= 0.0 || high < low) return
            minutesSeen = minutesSeen or (1L shl (nowMs / 60_000L - atMs / 60_000L).toInt())
            if (low < lo) lo = low
            if (high > hi) hi = high
        }
        fun high(): Double? = if (!priceUsd.isFinite() || priceUsd <= 0.0) null else
            hi.takeIf { java.lang.Long.bitCount(minutesSeen) >= BASE_MIN_MINUTES_9727 && hi <= lo * BASE_MAX_RANGE_9727 }
    }

    /** The coin's own observed marks of the last quarter hour: the high of the base it is on, or null. Synthetic marks are no witness. */
    fun baseHighOf9727(ts: TokenState, priceUsd: Double, nowMs: Long): Double? {
        val base = Base9727(priceUsd, nowMs)
        synchronized(ts.history) {
            for (i in ts.history.lastIndex downTo 0) ts.history.getOrNull(i)?.let { if (!it.synthetic) base.add(it) }
        }
        return base.high()
    }
    private const val BASE_WINDOW_MS_9727 = 15 * 60_000L
    private const val BASE_MIN_MINUTES_9727 = 12
    private const val BASE_MAX_RANGE_9727 = 1.6
}
