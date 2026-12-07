package com.lifecyclebot.perps

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9321StaticHeldMarkTest {
    private val now = 1_790_000_000_000L
    private fun quote(at: Long = now - 5_000, market: PerpsMarket = PerpsMarket.SOL, price: Double = 150.0) =
        PerpsMarketData(market = market, price = price, indexPrice = price, markPrice = price,
            fundingRate = 0.0, fundingRateAnnualized = 0.0, nextFundingTime = 0L,
            openInterestLong = 0.0, openInterestShort = 0.0, volume24h = 0.0,
            high24h = price, low24h = price, priceChange24hPct = 0.0, lastUpdate = at)

    @Test fun aValidHeldQuotePreservesItsExactProviderPriceAndTimestamp() {
        val data = quote()
        val mark = requireNotNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, data, now))
        assertEquals(data.price, mark.first, 0.0)
        assertEquals(data.lastUpdate, mark.second)
        assertNotEquals("reception time is not source time", now, mark.second)
    }

    @Test fun theExistingThirtySecondStopRefreshBoundaryIsUnchanged() {
        assertNotNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(now), now))
        assertNotNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(now - 30_000), now))
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(now - 30_001), now))
    }

    @Test fun aFutureProviderTimestampCannotBeMadeCurrentByTheMonitor() {
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(now + 1), now))
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(Long.MAX_VALUE), now))
    }

    @Test fun aMissingOrNegativeProviderTimestampIsNotAnObservedMark() {
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(0L), now))
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(-1L), now))
    }

    @Test fun aPositiveQuoteForAnotherEnumMarketCannotMarkThisLot() {
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(market = PerpsMarket.BTC), now))
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(market = PerpsMarket.DYN), now))
    }

    @Test fun nonfiniteZeroAndNegativeProviderPricesRemainRefused() {
        for (price in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -1.0))
            assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, quote(price = price), now))
    }

    @Test fun readingTheSameCachedDtoCannotRenewItsFreshnessWindow() {
        val cached = quote(at = now)
        for (elapsed in listOf(0L, 1_000L, 10_000L, 30_000L))
            assertEquals(now, requireNotNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, cached, now + elapsed)).second)
        assertNull(CryptoAltTrader.staticHeldMark9321(PerpsMarket.SOL, cached, now + 30_001L))
        assertEquals(now, cached.lastUpdate)
    }

    @Test fun theMonitorUsesTheObservedClockThroughItsExistingSameLotOwner() {
        val src = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val body = src.substringAfter("private suspend fun monitorPositions() {").substringBefore("private fun partialPosition6566(")
        assertTrue(body.contains("staticHeldMark9321(position.market, data, System.currentTimeMillis())"))
        assertTrue(body.contains("markObservedAt8866 = observed.second"))
        assertTrue(body.contains("markUpdatedAtMs = markObservedAt8866"))
        assertTrue(body.contains("val updated = CryptoCloseOutcome9320.update(positions, id,"))
        assertTrue(body.contains("it.openTime == position.openTime && it.isPaper == position.isPaper && it.canonicalAssetKey == position.canonicalAssetKey"))
        assertTrue(body.contains("publishSecondary = { if (it.isSpot) spotPositions[id] = it else leveragePositions[id] = it }"))
        assertTrue(body.contains("CONFIRMED_CLOSE_JOURNAL_RETRY_9320"))
        assertFalse(body.contains("else System.currentTimeMillis())"))
        assertTrue(src.contains("PaperStopLifecycle8521.eligibleMark8521(market, data, nowMs)"))
    }
}
