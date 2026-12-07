package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.CandleCoverage8284
import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import org.junit.Assert.*
import org.junit.Test

class Aate9322NativeHistoryProjectionTest {
    private val now = 1_728_086_400_000L
    private fun print(age: Long, price: Double, pool: String = "pool", mark: Boolean = false) =
        Print8128(now - age, price, if (mark) 0.0 else 1.0, true, "feed", pool, mark)
    private fun bar(closeAge: Long, price: Double, pool: String = "pool", high: Double = price + 1.0) =
        CandleCoverage8284.tag8284(
            Candle(now - closeAge - 60_000L, price, 10_000.0, 10.0, 10.0,
                openUsd = price, highUsd = high, lowUsd = price * 0.9,
                intervalMs8521 = 60_000L, periodVolumeUsd8521 = 10.0),
            CandleCoverage8284.Quality8284.VALID_POOL_OHLCV, "provider", pool)
    private fun read(prints: List<Print8128>, bars: List<Candle> = emptyList(), pool: String = "pool",
                     at: Long = now, sol: Double? = 1.0) =
        NativeHistory8521.prepare8521(bars, prints, sol, at, pool)

    @Test fun sameTimestampKeepsHighestQualityThenFirstStablePrint() {
        val a = print(0L, 2.0)
        val b = print(0L, 3.0)
        val candle = bar(0L, 20.0, high = 999.0)
        val first = read(listOf(a, b), listOf(candle))
        assertEquals(listOf(2.0), first.prices)
        assertEquals(2.0, first.high!!, 0.0)
        assertEquals(listOf(3.0), read(listOf(b, a), listOf(candle)).prices)
    }

    @Test fun inferredPoolRetainsItsOriginalNewestEncounterTie() {
        val a = print(0L, 2.0, "A")
        val b = print(0L, 3.0, "B")
        val unnamed = print(2L, 1.0, "")
        assertEquals(listOf(1.0, 2.0), read(listOf(a, b, unnamed), pool = "").prices)
        assertEquals(listOf(1.0, 3.0), read(listOf(b, a, unnamed), pool = "").prices)
        // Pool inference precedes quality selection: an equally recent closed bar was encountered first.
        assertEquals(listOf(1.0, 4.0), read(listOf(a, b, unnamed), listOf(bar(0L, 4.0, "C")), "").prices)
    }

    @Test fun fullHistoryAndFiveMinuteWindowKeepTheirExactBoundaries() {
        val rows = listOf(print(86_400_001L, 90.0), print(86_400_000L, 1.0),
            print(300_001L, 2.0), print(300_000L, 3.0), print(1L, 4.0),
            print(-1L, 99.0), print(0L, 88.0, "foreign"))
        val result = read(rows)
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0), result.prices)
        assertEquals(listOf(3.0, 4.0), result.recentPrices)
        assertEquals(result.recentPrices, result.bouncePrices)
        assertEquals(4.0, result.high!!, 0.0)
    }

    @Test fun freshestSelectedPriceCannotBeRenewedByForeignOrFutureData() {
        val rows = listOf(print(120_000L, 2.0), print(-10L, 9.0), print(0L, 8.0, "foreign"))
        assertEquals(listOf(2.0), read(rows).prices)
        assertTrue(read(rows, at = now + 1L).prices.isEmpty())
        assertNull(read(rows, at = now + 1L).high)
    }

    @Test fun bounceUsesExecutedShapeOnlyWhenFourSelectedPointsExist() {
        val executed = listOf(print(90_001L, 10.0), print(75_001L, 7.0),
            print(60_001L, 8.0), print(45_001L, 9.0))
        val marks = listOf(print(30_001L, 50.0, mark = true), print(15_001L, 60.0, mark = true))
        val result = read(marks + executed.reversed())
        assertEquals(listOf(10.0, 7.0, 8.0, 9.0), result.bouncePrices)
        assertEquals(listOf(10.0, 7.0, 8.0, 9.0, 50.0, 60.0), result.recentPrices)
        assertEquals(read(marks + executed.take(3)).recentPrices, read(marks + executed.take(3)).bouncePrices)
        // At equal quality the first mark owns the timestamp, so a later duplicate execution cannot add shape.
        val duplicated = listOf(executed.last().copy(priceOnly = true)) + executed + marks
        assertEquals(read(duplicated).recentPrices, read(duplicated).bouncePrices)
    }

    @Test fun returnedHistoriesHaveIndependentDetachedOwnership() {
        val rows = mutableListOf(print(30_001L, 1.0), print(15_001L, 2.0), print(1L, 3.0))
        val result = read(rows)
        rows.clear()
        assertEquals(listOf(1.0, 2.0, 3.0), result.prices)
        assertNotSame(result.prices, result.recentPrices)
        assertNotSame(result.recentPrices, result.bouncePrices)
        (result.prices as MutableList<Double>)[0] = 999.0
        assertEquals(listOf(1.0, 2.0, 3.0), result.recentPrices)
        (result.recentPrices as MutableList<Double>).clear()
        assertEquals(listOf(1.0, 2.0, 3.0), result.bouncePrices)
    }

    @Test fun invalidAndOverflowPricesStayUnknownWhileFiniteExtremesRetainBits() {
        val rows = listOf(print(6L, Double.NaN), print(5L, Double.POSITIVE_INFINITY), print(4L, 0.0),
            print(3L, -0.0), print(2L, Double.MIN_VALUE), print(1L, Double.MAX_VALUE))
        val exact = read(rows)
        assertEquals(listOf(Double.MIN_VALUE.toRawBits(), Double.MAX_VALUE.toRawBits()), exact.prices.map { it.toRawBits() })
        assertEquals(Double.MAX_VALUE.toRawBits(), exact.high!!.toRawBits())
        assertEquals(listOf((Double.MIN_VALUE * 2.0).toRawBits()), read(rows, sol = 2.0).prices.map { it.toRawBits() })
        assertTrue(read(rows, sol = null).prices.isEmpty())
        assertTrue(read(rows, sol = Double.NaN).prices.isEmpty())
    }
}
