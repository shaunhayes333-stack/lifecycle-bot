package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle

/** Exact stage inputs without copying/boxing the candidate's unused price history. */
internal object StageHistory9311 {
    private const val PRICE_WINDOW = 24

    data class Read(
        val trailing: List<Candle>,
        val validCount: Int,
        val recentRealCount: Int,
    )

    /** The reclaim rule consumes five valid prices in insertion order, including synthetic rows.
     * This is a new read of the original history; no timestamp filter, cache or pruning is introduced. */
    fun reclaimPrices9325(history: List<Candle>): List<Double> {
        val prices = ArrayList<Double>(5)
        synchronized(history) {
            for (index in history.lastIndex downTo 0) {
                val price = history[index].priceUsd
                if (!price.isFinite() || price <= 0.0) continue
                prices.add(price)
                if (prices.size == 5) break
            }
        }
        prices.reverse()
        return prices
    }

    /**
     * Price and corroborated-wick calculations consume the last 24 valid rows in insertion order.
     * Stage eligibility counts ALL valid/recent real rows, including rows before that window.
     * Keep those two populations separate; an out-of-order timestamp cannot stop the scan early.
     * This is a fresh read, with no cache, pruning or change to the stored candles.
     */
    fun read(history: List<Candle>, nowMs: Long, realWindowMs: Long): Read {
        val trailing = ArrayList<Candle>(PRICE_WINDOW)
        var validCount = 0
        var recentRealCount = 0
        synchronized(history) {
            for (index in history.lastIndex downTo 0) {
                val candle = history[index]
                if (!candle.priceUsd.isFinite() || candle.priceUsd <= 0.0) continue
                validCount++
                if (!candle.synthetic && nowMs - candle.ts in 0L..realWindowMs) recentRealCount++
                if (trailing.size < PRICE_WINDOW) trailing.add(candle)
            }
        }
        trailing.reverse()
        return Read(trailing, validCount, recentRealCount)
    }
}
