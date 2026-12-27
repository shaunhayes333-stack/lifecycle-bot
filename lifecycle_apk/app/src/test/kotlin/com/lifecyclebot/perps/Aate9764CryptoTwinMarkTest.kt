package com.lifecyclebot.perps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9764CryptoTwinMarkTest {
    private val now = 1_798_000_000_000L
    private fun feed(price: Double = 96.0, at: Long = now, market: PerpsMarket = PerpsMarket.SOL) =
        PerpsMarketData(market, price, price, price, 0.0, 0.0, 0L, 0.0, 0.0, 0.0, price, price, 0.0, at)

    @Test fun cachedReadExpiresByProviderClockBeforeItCanDriveAnEviction() {
        val cached = feed()
        for (elapsed in listOf(0L, 5_000L, 30_000L)) {
            assertEquals(96.0 to now, CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, cached, now + elapsed))
        }
        assertNull(CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, cached, now + 30_001L))
        assertNull(CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, null, now))
    }

    @Test fun staticMarksRequireTheRightMarketAndRetainTheSpikeGuard() {
        for (quote in listOf(feed(market = PerpsMarket.BTC), feed(at = now + 1), feed(at = 0L),
            feed(9.99), feed(1000.01), feed(Double.NaN), feed(Double.POSITIVE_INFINITY))) {
            assertNull(CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, quote, now))
        }
        for (px in listOf(10.0, 1000.0)) {
            assertEquals(px to now, CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, feed(px), now))
        }
        assertNull(CryptoTwin8883.staticMark9764(PerpsMarket.DYN, 100.0, feed(market = PerpsMarket.DYN), now))
    }

    @Test fun aFreshButEarlierTickCannotRollBackAMarkOrGradeTheExtraHour() {
        assertNull(CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, feed(at = now - 1L), now, now))
        assertEquals(96.0 to now, CryptoTwin8883.staticMark9764(PerpsMarket.SOL, 100.0, feed(), now, now))
    }

    @Test fun aDynamicExtensionUsesItsNewObservationRatherThanTheStaleCapTimestamp() {
        val key = "solana|orcaEKTdK7LKz57vaAYr9QeNsVEPfiu6QeMU1kektZE"
        val capAt = now - CryptoTwin8883.HOLD_EXT_MS_8924
        val cap = CryptoAltTrader.AltPosition(
            id = "dynamic", market = PerpsMarket.DYN, direction = PerpsDirection.LONG,
            isSpot = true, isPaper = false, canonicalAssetKey = key, markAssetKey = key,
            markUpdatedAtMs = capAt, entryPrice = 100.0, currentPrice = 101.0, sizeSol = 0.1,
            leverage = 1.0, takeProfitPrice = 115.0, stopLossPrice = 95.0, aiScore = 72,
            aiConfidence = 70, reasons = emptyList(), openTime = capAt - 60_000L,
        )
        assertFalse(cap.hasTrustedMark(now))
        val extended = requireNotNull(CryptoTwin8883.extensionMark9764(cap, 105.0 to now, now, now))
        assertTrue(extended.hasTrustedMark(now))
        assertEquals(now, extended.markUpdatedAtMs)
        assertEquals(key, extended.markAssetKey)
        assertEquals(105.0, extended.currentPrice, 0.0)
        assertEquals(capAt, cap.markUpdatedAtMs)
        for (at in listOf(now - 1L, now + 1L))
            assertNull(CryptoTwin8883.extensionMark9764(cap, 105.0 to at, now, now))
        assertNull(CryptoTwin8883.extensionMark9764(cap, 105.0 to now, now, now + 60_001L))
    }
}
