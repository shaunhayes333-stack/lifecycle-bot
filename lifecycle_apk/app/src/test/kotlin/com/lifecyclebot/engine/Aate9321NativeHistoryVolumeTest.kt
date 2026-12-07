package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import org.junit.Assert.*
import org.junit.Test

class Aate9321NativeHistoryVolumeTest {
    private val now = 1_728_086_400_000L
    private fun print(age: Long, sol: Double, source: String = "feed", pool: String = "pool") =
        Print8128(now - age, 1.0 + age / 1e8, sol, true, source, pool)
    private fun series(values: List<Double>, source: String = "feed", lastAge: Long = 1L): List<Print8128> =
        values.mapIndexed { i, value -> print((values.lastIndex - i) * 15_000L + lastAge, value, source) }
    private fun read(prints: List<Print8128>, at: Long = now) =
        NativeHistory8521.prepare8521(emptyList(), prints, 100.0, at, "pool")

    @Test fun onlyTheExistingEightVolumePeriodsAreUsedWhileAllPricesRemain() {
        val prints = series(List(12) { 1e300 } + List(5) { 1.0 } + List(3) { 3.0 })
        val result = read(prints.reversed())
        assertEquals(3.0, result.volumeRatio!!, 0.0)
        assertEquals(20, result.prices.size)
        assertEquals(prints.map { it.priceSol * 100.0 }, result.prices)
        assertEquals(result.prices, result.recentPrices)
        assertEquals(result.prices, result.bouncePrices)
    }

    @Test fun aNewerIncompleteSourceCannotHideAnOlderCompleteSource() {
        val complete = series(List(5) { 1.0 } + List(3) { 2.0 }, "complete", 15_001L)
        val incomplete = listOf(print(1L, 1000.0, "incomplete"))
        assertEquals(2.0, read(incomplete + complete.reversed()).volumeRatio!!, 0.0)
    }

    @Test fun tiedNewestSourcesKeepTheirOriginalChronologicalEncounterOrder() {
        val a = series(List(5) { 1.0 } + List(3) { 2.0 }, "A")
        val b = series(List(5) { 1.0 } + List(3) { 3.0 }, "B")
        // Stable equal-time order is source authority; source names do not break the tie.
        assertEquals(2.0, read(a + b).volumeRatio!!, 0.0)
        assertEquals(3.0, read(b + a).volumeRatio!!, 0.0)
    }

    @Test fun missingPeriodsStayMissingAndPermitTheExistingSourceFallback() {
        val gap = listOf(300_001L, 30_001L, 15_001L, 1L).map { print(it, 1.0, "gap") }
        assertNull(read(gap).volumeRatio)
        val complete = series(List(5) { 2.0 } + List(3) { 6.0 }, "complete", 45_001L)
        assertEquals(3.0, read(gap + complete).volumeRatio!!, 0.0)
    }

    @Test fun marksBadVolumeFuturePrintsAndAnotherPoolCannotSupplyVolume() {
        val base = series(List(5) { 1.0 } + List(3) { 2.0 })
        val ignored = listOf(
            print(0L, 1e300).copy(priceOnly = true),
            print(0L, Double.NaN), print(0L, Double.POSITIVE_INFINITY),
            print(0L, -1.0), print(0L, 0.0), print(-1L, 1e300),
            print(0L, 1e300, pool = "other"),
        )
        val result = read(ignored + base)
        assertEquals(2.0, result.volumeRatio!!, 0.0)
        assertEquals(9, result.prices.size) // one deduplicated present mark, no future/foreign point
        assertTrue(result.prices.all { it < 1000.0 })
    }

    @Test fun finiteSummationOverflowStaysUnknownAndSubnormalVolumeStaysObserved() {
        val overflow = series(List(8) { Double.MAX_VALUE }).flatMap { listOf(it, it) }
        assertNull(read(overflow).volumeRatio)
        val tiny = series(List(5) { Double.MIN_VALUE } + List(3) { 2.0 * Double.MIN_VALUE })
        assertEquals(2.0, read(tiny).volumeRatio!!, 0.0)
        assertEquals(8, read(overflow).prices.size)
    }

    @Test fun equalTimestampPrintsKeepTheirOriginalFloatingPointSumOrder() {
        val rows = ArrayList<Print8128>()
        repeat(8) { period ->
            val values = if (period < 5) listOf(1e16, 1.0, 1.0) else listOf(1.0, 1.0, 1e16)
            for (value in values) rows += print((7L - period) * 15_000L + 1L, value)
        }
        val prior = List(5) { (0.0 + 1e16) + 1.0 + 1.0 }.average()
        val recent = List(3) { (0.0 + 1.0) + 1.0 + 1e16 }.average()
        assertEquals((recent / prior).toRawBits(), read(rows).volumeRatio!!.toRawBits())
        assertTrue(read(rows).volumeRatio!! > 1.0)
    }

    @Test fun unfinishedPeriodsBecomeVolumeOnlyAtTheirOriginalClosingBoundary() {
        val rows = series(List(3) { 1.0 }) + print(0L, 1.0)
        assertNull(read(rows).volumeRatio)
        assertNull(read(rows, now + 14_999L).volumeRatio)
        assertEquals(1.0, read(rows, now + 15_000L).volumeRatio!!, 0.0)
    }

    @Test fun aFreshMarkCannotRenewVolumeBeyondTheExactFreshnessBoundary() {
        val rows = series(List(5) { 1.0 } + List(3) { 2.0 }, lastAge = 120_001L) +
            print(0L, 0.0).copy(priceOnly = true)
        assertEquals(2.0, read(rows).volumeRatio!!, 0.0)
        assertNull(read(rows, now + 1L).volumeRatio)
        assertFalse(read(rows, now + 1L).prices.isEmpty())
    }
}
