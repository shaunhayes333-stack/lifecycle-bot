package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.CoinLife9603

/** Exact stage inputs without copying/boxing the candidate's unused price history. */
internal object StageHistory9311 {
    private const val PRICE_WINDOW = 24

    /**
     * [trailing] is the last 24 valid rows: the local shape (run-up, pullback, wick) the stage tests read.
     * [life] is the corroborated peak over EVERY valid row the coin holds (V5.0.9603): where the coin's own
     * peak is, however long ago it printed. Before 9603 the peak was the highest of [trailing] only, so a coin that had
     * fallen for longer than 24 rows read as sitting at its high.
     */
    data class Read(
        val trailing: List<Candle>,
        val validCount: Int,
        val recentRealCount: Int,
        val life: CoinLife9603.Peak9603,
        /** V5.0.9724 — the last hour's observed prices by five-minute slot, from the same rows; synthetic rows are not prices. */
        val hour: CoinLife9603.Hour9724 = CoinLife9603.Hour9724(),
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
     * One walk of the history, newest to oldest. Price and corroborated-wick calculations consume the last 24 valid
     * rows in insertion order. Stage eligibility counts ALL valid/recent real rows, including rows before that window,
     * and the life peak is marked from all of them. Keep those populations separate; an out-of-order timestamp cannot
     * stop the scan early. This is a fresh read, with no cache, pruning or change to the stored candles.
     */
    fun read(history: List<Candle>, nowMs: Long, realWindowMs: Long): Read {
        val trailing = ArrayList<Candle>(PRICE_WINDOW)
        val life = CoinLife9603.Peak9603()
        val hour = CoinLife9603.Hour9724()
        var validCount = 0
        var recentRealCount = 0
        synchronized(history) {
            for (index in history.lastIndex downTo 0) {
                val candle = history[index]
                if (!candle.priceUsd.isFinite() || candle.priceUsd <= 0.0) continue
                validCount++
                if (!candle.synthetic && nowMs - candle.ts in 0L..realWindowMs) recentRealCount++
                if (trailing.size < PRICE_WINDOW) trailing.add(candle)
                life.mark(candle.priceUsd, candle.ts)
                if (!candle.synthetic && nowMs - candle.ts in 0L..3_600_000L) hour.mark(candle.priceUsd, candle.ts)
            }
        }
        trailing.reverse()
        return Read(trailing, validCount, recentRealCount, life, hour)
    }
}
