package com.lifecyclebot.perps

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9773StaticEvictionMarkTest {
    private val now = 1_798_000_000_000L
    private val sol = CryptoAltTrader.AltPosition(
        id = "SOL-spot", market = PerpsMarket.SOL, direction = PerpsDirection.LONG,
        isSpot = true, isPaper = true, canonicalAssetKey = "So11111111111111111111111111111111111111112",
        markAssetKey = "SOL", markUpdatedAtMs = now, entryPrice = 100.0, currentPrice = 100.0,
        sizeSol = 0.1, leverage = 1.0, takeProfitPrice = 115.0, stopLossPrice = 95.0,
        aiScore = 65, aiConfidence = 70, reasons = emptyList(), openTime = now - 46 * 60_000L,
    )

    private fun allows(pos: CryptoAltTrader.AltPosition, at: Long = now) =
        CryptoAltTrader.staticEvictionAllowed9773(pos, pos, at)

    @Test fun anExpiredFlatMarkCannotDriveAStagnantSaleInEitherMode() {
        for (paper in listOf(true, false)) {
            val lot = sol.copy(isPaper = paper, markUpdatedAtMs = now - 30_000L)
            assertEquals("STAGNANT", CryptoAltTrader.evict8883(0.0, now - lot.openTime, 0, null).kind)
            assertTrue(allows(lot))
            assertFalse(allows(lot, now + 1L))
            assertEquals(now - 30_000L, lot.markUpdatedAtMs)
        }
    }

    @Test fun heldAndVirtualStaticMarksShareClockIdentityAndSpikeBounds() {
        for (market in listOf(PerpsMarket.SOL, PerpsMarket.BTC))
            for (at in listOf(0L, -1L, now - 30_001L, now - 30_000L, now, now + 1L, Long.MAX_VALUE))
                for (price in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, 9.99, 10.0, 96.0, 1000.0, 1000.01)) {
                    val quote = PerpsMarketData(market, price, price, price, 0.0, 0.0, 0L, 0.0, 0.0, 0.0, price, price, 0.0, at)
                    val held = sol.copy(markAssetKey = market.name, markUpdatedAtMs = at, currentPrice = price)
                    assertEquals("market=$market at=$at price=$price",
                        CryptoTwin8883.staticMark9764(sol.market, sol.entryPrice, quote, now) != null, allows(held))
                }
        for (entry in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertFalse(allows(sol.copy(entryPrice = entry)))
        assertFalse(allows(sol.copy(markAssetKey = "")))
        assertFalse(allows(sol.copy(markAssetKey = "sol")))
    }

    @Test fun anOlderRankingCannotCloseANewerSnapshotOrAReleasedLot() {
        val losing = sol.copy(currentPrice = 96.0)
        assertTrue(allows(losing))
        assertFalse(CryptoAltTrader.staticEvictionAllowed9773(losing, sol, now))
        assertFalse(CryptoAltTrader.staticEvictionAllowed9773(losing, null, now))
        assertFalse(allows(losing, now + 30_001L))
    }

    @Test fun onlyDiscretionaryEvictionAndBothReplacementPathsUseTheGuard() {
        val src = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val eviction = src.substringAfter("private fun evictStagnantAndLosers()").substringBefore("private fun evictWeakestForReplacement")
        assertTrue(eviction.indexOf("!evictionCurrent9773(pos, now)") in 0 until eviction.indexOf("pos.getPnlPct()"))
        assertTrue(eviction.indexOf("!evictionCurrent9773(pos)") in 0 until eviction.indexOf("closePosition(id, why8883)"))
        assertTrue(eviction.contains("pos.isDynamic && !pos.hasTrustedMark(now)"))
        for (method in listOf("evictWeakestForReplacement", "rotateWeakPaperExposure7244")) {
            val body = src.substringAfter("private fun $method(").substringBefore("\n    }")
            assertTrue(body.indexOf(".filter { evictionCurrent9773(it, now) }") in 0 until body.indexOf("it.getPnlPct()"))
            assertTrue(body.indexOf("!evictionCurrent9773(candidate)") in 0 until body.indexOf("closePosition("))
        }
        assertFalse(src.substringBefore("internal fun staticEvictionAllowed9773(").contains("evictionCurrent9773("))
        assertFalse(src.substringAfter("private suspend fun monitorPositions()").contains("evictionCurrent9773("))
    }
}
