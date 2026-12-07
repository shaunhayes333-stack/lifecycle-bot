package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.v3.scoring.SniperPriceBasis8535
import org.junit.Assert.*
import org.junit.Test

class Aate9320SniperPriceClockTest {
    private fun c(at: Long, price: Double, synthetic: Boolean = false) =
        Candle(at, price, 0.0, 0.0, 0.0, synthetic = synthetic)

    @Test fun futureOnlyHistoryDoesNotFabricateAnObservedLaunchBasis() {
        val history = listOf(c(Long.MAX_VALUE, 1.0))
        assertNull(SniperPriceBasis8535.firstTradablePrice8535(history))
        assertNull(SniperPriceBasis8535.changeFromFirstPct8535(history, 1.1))
    }

    @Test fun firstObservedPrintStillWinsAcrossShuffledAndFutureRows() {
        val history = listOf(c(Long.MAX_VALUE, 99.0), c(3_000L, 3.0), c(1_000L, 1.0), c(2_000L, 2.0))
        assertEquals(1.0, SniperPriceBasis8535.firstTradablePrice8535(history)!!, 0.0)
        assertEquals(200.0, SniperPriceBasis8535.changeFromFirstPct8535(history, 3.0)!!, 1e-9)
    }

    @Test fun aPrintBecomesObservableAtItsOwnTimestamp() {
        val history = listOf(c(10_000L, 1.0))
        assertNull(SniperPriceBasis8535.firstTradablePrice8535(history, 9_999L))
        assertNull(SniperPriceBasis8535.changeFromFirstPct8535(history, 1.1, 9_999L))
        assertEquals(1.0, SniperPriceBasis8535.firstTradablePrice8535(history, 10_000L)!!, 0.0)
        assertEquals(10.0, SniperPriceBasis8535.changeFromFirstPct8535(history, 1.1, 10_000L)!!, 1e-9)
    }

    @Test fun syntheticUndatedAndInvalidPricesRemainUnknown() {
        val history = listOf(c(1_000L, 1.0, true), c(0L, 1.0), c(-1L, 1.0),
            c(1_000L, Double.NaN), c(1_000L, Double.POSITIVE_INFINITY), c(1_000L, -1.0), c(1_000L, 0.0))
        assertNull(SniperPriceBasis8535.firstTradablePrice8535(history))
        assertNull(SniperPriceBasis8535.changeFromFirstPct8535(history, 1.0))
        assertNull(SniperPriceBasis8535.changeFromFirstPct8535(listOf(c(1_000L, 1.0)), Double.NaN))
    }
}
