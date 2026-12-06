package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle

/** Preserve the entry readers' exact evidence windows without materializing their unused history. */
internal object EntryHistory9304 {
    data class Dip(val candleHigh: Double, val volumeVsAverage: Double)

    /** The dip thesis uses the complete preferred chart for its peak and average, not a shortened tail. */
    fun dip(preferred: List<Candle>, fallback: List<Candle>): Dip {
        synchronized(preferred) {
            if (preferred.isNotEmpty()) return scanDip(preferred)
        }
        return synchronized(fallback) { scanDip(fallback) }
    }

    private fun scanDip(history: List<Candle>): Dip {
        var high = 0.0
        var seenHigh = false
        var sum = 0.0
        var count = 0
        var latestVolume = 0.0
        val end = history.size
        for (i in 0 until end) {
            val candle = history.getOrNull(i) ?: continue
            val candidate = if (candle.highUsd > 0.0) candle.highUsd else candle.priceUsd
            high = if (seenHigh) maxOf(high, candidate) else candidate
            seenHigh = true
            val volume = if (candle.volumeH1 > 0.0) candle.volumeH1 else candle.volume24h
            // Same positive-volume predicate, forward summation order and unknown behavior as the former reader.
            if (volume > 0.0) {
                sum += volume
                count++
                latestVolume = volume
            }
        }
        val average = if (count >= 3) sum / count else 0.0
        val ratio = if (count >= 3 && average > 0.0) (latestVolume / average).coerceIn(0.0, 10.0) else 1.0
        return Dip(high, ratio)
    }

    /** Last eight finite positive closes, retaining the earliest low on ties and the original four-sample minimum. */
    fun dipBounce(history: List<Candle>, buyPressurePct: Double, volumeVsAverage: Double): Boolean {
        val prices = DoubleArray(8)
        var count = 0
        synchronized(history) {
            for (i in history.lastIndex downTo 0) {
                val price = history.getOrNull(i)?.priceUsd ?: continue
                if (!price.isFinite() || price <= 0.0) continue
                prices[count++] = price
                if (count == prices.size) break
            }
        }
        if (count < 4) return false
        var low = prices[count - 1]
        var lowPosition = 0
        // The array is newest first; visit in the original chronological order for equal lows.
        for (i in count - 2 downTo 0) {
            if (prices[i] < low) {
                low = prices[i]
                lowPosition = count - 1 - i
            }
        }
        return lowPosition <= count - 3 && prices[0] >= low * 1.02 &&
            buyPressurePct >= 50.0 && volumeVsAverage >= 0.8
    }

    /** Null retains the caller's unmeasured fallback; a non-null result retains its existing measured counter. */
    fun expressVolumeSurge(history: List<Candle>): Double? {
        val volumes = DoubleArray(13)
        var count = 0
        synchronized(history) {
            for (i in history.lastIndex downTo 0) {
                val volume = history.getOrNull(i)?.volume24h ?: continue
                if (!volume.isFinite() || volume <= 0.0) continue
                volumes[count++] = volume
                if (count == volumes.size) break
            }
        }
        if (count < 7) return null
        var sum = 0.0
        for (i in count - 1 downTo 1) sum += volumes[i]
        val mean = sum / (count - 1)
        if (!mean.isFinite() || mean <= 0.0) return null
        val ratio = volumes[0] / mean
        return if (ratio.isFinite()) ratio.coerceIn(0.0, 50.0) else 0.0
    }
}
