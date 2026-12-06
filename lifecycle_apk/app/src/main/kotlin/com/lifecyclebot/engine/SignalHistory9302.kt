package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle

/** The exact trailing evidence consumed by a signal, without copying its unused history. */
internal object SignalHistory9302 {
    data class Window(val candles: List<Candle>, val volumes: List<Double>)

    /** Raw tail for provenance checks: invalid points are evidence and stay in the window. */
    fun tail(history: List<Candle>, count: Int): List<Candle> = synchronized(history) {
        require(count >= 0)
        val end = history.size
        val start = (end - count).coerceAtLeast(0)
        ArrayList<Candle>(end - start).also { out ->
            for (i in start until end) history.getOrNull(i)?.let(out::add)
        }
    }

    fun read(history: List<Candle>, priceCount: Int, volumeCount: Int = 0): Window {
        require(priceCount > 0 && volumeCount >= 0)
        val candles = ArrayList<Candle>(priceCount)
        val volumes = ArrayList<Double>(volumeCount)
        synchronized(history) {
            for (i in history.lastIndex downTo 0) {
                // Some legacy writers do not hold this monitor. Skip an absent row;
                // callers retain their existing unavailable-data fallback on a read race.
                val candle = history.getOrNull(i) ?: continue
                if (!candle.priceUsd.isFinite() || candle.priceUsd <= 0.0) continue
                if (candles.size < priceCount) candles.add(candle)
                if (volumes.size < volumeCount && !candle.synthetic) {
                    val volume = candle.vol
                    if (volume.isFinite() && volume > 0.0) volumes.add(volume)
                }
                // Real volume may be older than the latest priced bars. Stop only when
                // BOTH independent windows are complete, retaining their original order.
                if (candles.size == priceCount && volumes.size == volumeCount) break
            }
        }
        candles.reverse()
        volumes.reverse()
        return Window(candles, volumes)
    }
}
