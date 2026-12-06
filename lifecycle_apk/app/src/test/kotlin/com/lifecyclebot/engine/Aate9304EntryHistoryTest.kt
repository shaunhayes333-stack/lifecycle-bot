package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import org.junit.Assert.*
import org.junit.Test

/** The allocation repair must retain earlier peaks, sparse valid observations and exact arithmetic. */
class Aate9304EntryHistoryTest {
    private fun candle(i: Int, price: Double = i + 1.0, h1: Double = i + 2.0,
                       h24: Double = i + 3.0, high: Double = 0.0) =
        Candle(i * 1_000L, price, 10_000.0, h1, h24, highUsd = high, synthetic = i % 3 == 0)

    private fun oldDip(history: List<Candle>): EntryHistory9304.Dip {
        val copy = history.toList()
        val high = copy.maxOfOrNull { if (it.highUsd > 0.0) it.highUsd else it.priceUsd } ?: 0.0
        val volumes = copy.mapNotNull { (if (it.volumeH1 > 0.0) it.volumeH1 else it.volume24h).takeIf { v -> v > 0.0 } }
        val ratio = if (volumes.size >= 3) {
            val average = volumes.average()
            if (average > 0.0) (volumes.last() / average).coerceIn(0.0, 10.0) else 1.0
        } else 1.0
        return EntryHistory9304.Dip(high, ratio)
    }

    private fun oldBounce(history: List<Candle>, pressure: Double, volume: Double): Boolean {
        val prices = history.toList().map { it.priceUsd }.filter { it.isFinite() && it > 0.0 }.takeLast(8)
        if (prices.size < 4) return false
        val lowIndex = prices.indices.minByOrNull { prices[it] } ?: 0
        return lowIndex <= prices.size - 3 && prices.last() >= prices[lowIndex] * 1.02 && pressure >= 50.0 && volume >= 0.8
    }

    private fun oldExpress(history: List<Candle>): Double? {
        val bars = history.toList().filter { it.volume24h.isFinite() && it.volume24h > 0.0 }.takeLast(13)
        if (bars.size < 7) return null
        val prior = bars.dropLast(1)
        val mean = prior.sumOf { it.volume24h } / prior.size
        if (!mean.isFinite() || mean <= 0.0) return null
        val ratio = bars.last().volume24h / mean
        return if (ratio.isFinite()) ratio.coerceIn(0.0, 50.0) else 0.0
    }

    private fun sameNumber(expected: Double, actual: Double) = assertEquals(expected.toBits(), actual.toBits())

    @Test fun dipKeepsTheWholePreferredPeakAndVolumePopulation() {
        val fallback = List(900) { candle(it, price = 20.0, high = if (it == 0) 40_000.0 else 0.0) }
        val preferred = List(60) { candle(it, price = 10.0, h1 = if (it == 0) 50_000.0 else 10.0,
            high = if (it == 0) 1_000.0 else 0.0) }
        assertEquals(oldDip(preferred), EntryHistory9304.dip(preferred, fallback))
        assertEquals(1_000.0, EntryHistory9304.dip(preferred, fallback).candleHigh, 0.0)
        assertEquals(oldDip(fallback), EntryHistory9304.dip(emptyList(), fallback))
        assertEquals(40_000.0, EntryHistory9304.dip(emptyList(), fallback).candleHigh, 0.0)
        assertEquals(EntryHistory9304.Dip(0.0, 1.0), EntryHistory9304.dip(emptyList(), emptyList()))
    }

    @Test fun dipSummaryPreservesArithmeticAndUnknownReadings() {
        val readings = listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.MIN_VALUE, 1.0, 1e100, Double.MAX_VALUE)
        for (size in listOf(0, 1, 2, 3, 7, 13, 60, 900)) for (offset in readings.indices) {
            val history = List(size) { i -> candle(i, price = readings[(i + offset) % readings.size],
                h1 = readings[(i * 3 + offset) % readings.size], h24 = readings[(i * 5 + offset) % readings.size],
                high = readings[(i * 7 + offset) % readings.size]) }
            val expected = oldDip(history)
            val actual = EntryHistory9304.dip(emptyList(), history)
            sameNumber(expected.candleHigh, actual.candleHigh)
            sameNumber(expected.volumeVsAverage, actual.volumeVsAverage)
        }
    }

    @Test fun bouncePreservesSparseClosesTieOrderAndThresholds() {
        val cases = (0..25).map { size -> List(size) { i -> candle(i, price = when (i % 6) {
            0 -> Double.NaN; 1 -> 10.0; 2 -> 9.0; 3 -> 9.0; 4 -> 9.18; else -> 0.0
        }) } } + listOf(List(900) { i -> candle(i, price = if (i < 20) (10 + i).toDouble() else Double.NaN) })
        for (history in cases) for (pressure in listOf(49.999, 50.0, Double.NaN)) for (volume in listOf(0.7999, 0.8, Double.NaN))
            assertEquals(oldBounce(history, pressure, volume), EntryHistory9304.dipBounce(history, pressure, volume))
        val tied = listOf(9.0, 10.0, 9.0, 9.18).mapIndexed { i, price -> candle(i, price) }
        assertTrue("equal late low must not replace the earlier low", EntryHistory9304.dipBounce(tied, 50.0, 0.8))
    }

    @Test fun expressPreservesMeasuredStateSparseVolumeAndOverflow() {
        val values = listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, Double.MIN_VALUE, 1.0, 10.0, Double.MAX_VALUE)
        for (size in listOf(0, 6, 7, 12, 13, 14, 50, 900)) for (offset in values.indices) {
            val history = List(size) { i -> candle(i, price = Double.NaN, h24 = values[(i + offset) % values.size]) }
            assertEquals(oldExpress(history)?.toBits(), EntryHistory9304.expressVolumeSurge(history)?.toBits())
        }
        val sparse = List(900) { i -> candle(i, h24 = if (i < 13) i + 1.0 else Double.NaN) }
        assertEquals(oldExpress(sparse), EntryHistory9304.expressVolumeSurge(sparse))
        val overflowRatio = List(7) { candle(it, h24 = if (it == 6) Double.MAX_VALUE else Double.MIN_VALUE) }
        assertEquals("overflow ratio is measured but returns the prior zero fallback", 0.0,
            EntryHistory9304.expressVolumeSurge(overflowRatio)!!, 0.0)
    }

    @Test fun denseTailReadersDoNotReadUnusedHistoryButDipStillReadsItsFullChart() {
        val data = List(10_000) { candle(it) }
        var reads = 0
        val history = object : AbstractList<Candle>() {
            override val size: Int get() = data.size
            override fun get(index: Int): Candle { reads++; return data[index] }
        }
        EntryHistory9304.dipBounce(history, 50.0, 1.0)
        assertEquals(8, reads)
        reads = 0
        EntryHistory9304.expressVolumeSurge(history)
        assertEquals(13, reads)
        reads = 0
        assertEquals(oldDip(data), EntryHistory9304.dip(emptyList(), history))
        assertEquals("the historical peak and average must not be truncated", data.size, reads)
    }
}
