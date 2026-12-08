package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FlowRead8546
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.*
import org.junit.Test

/** Flow aggregation must retain every original decision input while dropping temporary partitions. */
class Aate9333FlowReadAllocationTest {
    private val now = 1_000_000L

    private fun print(age: Long, sol: Double, buy: Boolean, price: Double = 1.0, mark: Boolean = false) =
        TradeTape8100.Print8128(now - age, price, sol, buy, "fixture", "pool", mark)

    private fun six() = listOf(
        print(300_000L, 2.0, true, 1.0),
        print(120_001L, 4.0, true, 2.0),
        print(120_000L, 6.0, true, 3.0),
        print(60_000L, 4.0, false, 4.0),
        print(1L, 2.0, false, 5.0),
        print(0L, 2.0, true, 6.0),
    )

    private fun bits(expected: Double, actual: Double) =
        assertEquals(expected.toRawBits(), actual.toRawBits())

    @Test fun inclusiveWindowsKeepAllCountsAmountsAndAbsorption() {
        val flow = FlowRead8546.of8546(six(), now, 7)
        assertTrue(flow.known)
        assertEquals(2, flow.buys2m); assertEquals(2, flow.sells2m)
        assertEquals(4, flow.buys5m); assertEquals(2, flow.sells5m)
        bits(8.0, flow.buySol2m); bits(6.0, flow.sellSol2m)
        bits(14.0, flow.buySol5m); bits(6.0, flow.sellSol5m)
        bits(4.0 / 3.0, flow.buySizeTrend)
        bits(2.0, flow.netSol2m); bits(8.0, flow.netSol5m)
        bits(8.0 / 14.0, flow.buyShareSol2m)
        assertTrue(flow.absorbing)
        assertEquals(7, flow.smartWallets5m)
    }

    @Test fun futureExpiredPriceOnlyAndInvalidAmountsDoNotBecomeExecutedFlow() {
        val ignored = listOf(
            print(-1L, 100.0, true), print(300_001L, 100.0, true),
            print(0L, 100.0, true, mark = true),
            print(0L, Double.NaN, true), print(0L, Double.POSITIVE_INFINITY, true),
            print(0L, Double.NEGATIVE_INFINITY, true), print(0L, 0.0, true),
            print(0L, -0.0, true), print(0L, -1.0, true),
        )
        val wanted = FlowRead8546.of8546(six(), now, -3)
        assertEquals(wanted, FlowRead8546.of8546(ignored + six() + ignored, now, -3))
        val unknown = FlowRead8546.of8546(six().dropLast(1) + ignored, now, -3)
        assertFalse(unknown.known)
        assertEquals(0, unknown.buys2m); assertEquals(0, unknown.sells2m)
        assertEquals(0, unknown.buys5m); assertEquals(0, unknown.sells5m)
        bits(0.0, unknown.buySol2m); bits(0.0, unknown.sellSol2m)
        bits(0.0, unknown.buySol5m); bits(0.0, unknown.sellSol5m)
        assertTrue(unknown.buySizeTrend.isNaN()); assertTrue(unknown.buyShareSol2m.isNaN())
        assertFalse(unknown.absorbing)
        assertEquals(-3, unknown.smartWallets5m)
    }

    @Test fun missingBuyerWindowsAndEmptySideRetainUnknownTrendAndPositiveZero() {
        val sells = List(6) { print(it.toLong(), 1.0, false) }
        val flow = FlowRead8546.of8546(sells, now)
        assertTrue(flow.known)
        assertEquals(0, flow.buys2m); assertEquals(0, flow.buys5m)
        assertEquals(6, flow.sells2m); assertEquals(6, flow.sells5m)
        bits(0.0, flow.buySol2m); bits(0.0, flow.buySol5m)
        bits(0.0, flow.buyShareSol2m)
        assertTrue(flow.buySizeTrend.isNaN()); assertFalse(flow.absorbing)
        for (age in listOf(0L, 120_001L)) {
            val buys = List(6) { print(age, 1.0, true) }
            val oneWindow = FlowRead8546.of8546(buys, now)
            assertTrue(oneWindow.known); assertTrue(oneWindow.buySizeTrend.isNaN())
            bits(0.0, oneWindow.sellSol2m); bits(0.0, oneWindow.sellSol5m)
        }
    }

    @Test fun positiveInfinityIsStillAnEligiblePriceButMissingLowsAreNot() {
        val infiniteRecent = six().map {
            if (now - it.atMs <= 120_000L) it.copy(priceSol = Double.POSITIVE_INFINITY) else it
        }
        assertTrue(FlowRead8546.of8546(infiniteRecent, now).absorbing)
        assertFalse(FlowRead8546.of8546(six().map { it.copy(priceSol = Double.POSITIVE_INFINITY) }, now).absorbing)
        for (price in listOf(Double.NaN, Double.NEGATIVE_INFINITY, 0.0, -0.0, -1.0)) {
            val noRecentLow = six().map { if (now - it.atMs <= 120_000L) it.copy(priceSol = price) else it }
            val noPriorLow = six().map { if (now - it.atMs > 120_000L) it.copy(priceSol = price) else it }
            assertFalse(FlowRead8546.of8546(noRecentLow, now).absorbing)
            assertFalse(FlowRead8546.of8546(noPriorLow, now).absorbing)
        }
    }

    @Test fun eachWindowAndTotalKeepTheirOwnOriginalAdditionOrder() {
        val prints = listOf(
            print(0L, 1e16, true), print(120_001L, 1.0, true),
            print(1L, 1.0, true), print(120_002L, 1.0, true),
            print(2L, 1.0, true), print(120_003L, 1.0, true),
        )
        val flow = FlowRead8546.of8546(prints, now)
        bits(1e16, flow.buySol2m)
        bits(1e16, flow.buySol5m)
        bits((1e16 / 3.0) / 1.0, flow.buySizeTrend)
        // Combining the already rounded window totals would wrongly produce 1e16 + 4.
        assertNotEquals((flow.buySol2m + 3.0).toRawBits(), flow.buySol5m.toRawBits())
    }

    @Test fun finiteAmountsMayOverflowTheirSumWithoutChangingTheReadPolicy() {
        val prints = six().map { it.copy(sol = Double.MAX_VALUE) }
        val flow = FlowRead8546.of8546(prints, now)
        assertTrue(flow.known)
        bits(Double.POSITIVE_INFINITY, flow.buySol2m)
        bits(Double.POSITIVE_INFINITY, flow.sellSol2m)
        bits(Double.POSITIVE_INFINITY, flow.buySol5m)
        bits(Double.POSITIVE_INFINITY, flow.sellSol5m)
        assertTrue(flow.buySizeTrend.isNaN()); assertTrue(flow.buyShareSol2m.isNaN())
        assertFalse(flow.absorbing)
    }

    @Test fun timestampSubtractionAndInputOwnershipRemainUnchanged() {
        val wrapped = List(6) { print(0L, 1.0, true).copy(atMs = Long.MAX_VALUE) }
        assertTrue(FlowRead8546.of8546(wrapped, Long.MIN_VALUE).known)
        assertFalse(FlowRead8546.of8546(wrapped.map { it.copy(atMs = Long.MIN_VALUE) }, Long.MAX_VALUE).known)
        val input = six().toMutableList()
        val original = input.toList()
        val result = FlowRead8546.of8546(input, now)
        assertEquals(original, input)
        input.clear()
        assertEquals(FlowRead8546.of8546(original, now), result)
    }
}
