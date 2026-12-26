package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import org.junit.Assert.*
import org.junit.Test

class LiveRunnerEntryFeeTest {
    @Test fun rapidQuoteKeepsItsPrincipalBasisAndOffersOnceOnTheFeeCoveredCrossing() {
        val mint = "feeFixture_${System.nanoTime()}"
        val now = System.currentTimeMillis()
        val lot = Position(qtyToken = 100.0, entryPrice = 1.0, costSol = 0.05, entryTime = now - 120_000L,
            tradingMode = "MOONSHOT", isPaperPosition = false, positionId = "LIVE:$mint",
            entryLiquidityUsd = 1_000_000.0)
        val ts = TokenState(mint, symbol = "TEST", position = lot, lastPrice = 1.0,
            lastPriceUpdate = now, lastLiquidityUsd = 1_000_000.0)
        LiveProfitFixture9465(ts).use { f ->
            assertEquals(C.MutateResult.APPLIED, C.bookAppFee8418("fee:$mint", lot.positionId, 0.00045))
            val offers = mutableListOf<String>()
            fun tick(net: Double, offset: Long): Double {
                f.mark(net, atMs = now - 1_000L + offset)
                val p = P.rapidProfit9499(ts, now)!!
                assertEquals(net, p.pnlPct, 1e-9)
                LiveProfitLock9499.offer(ts, p, now) { _, fraction, reason ->
                    assertEquals(1.0, fraction, 0.0)
                    offers.add(reason)
                }
                return LiveProfitLock9499.saved(p, now)!!
            }
            assertEquals(0.5, tick(6.85, 0), 1e-9)
            assertEquals(1.4, tick(8.27, 1), 1e-9)
            assertTrue(offers.isEmpty())
            tick(1.2, 2)
            val reason = offers.single()
            assertTrue(LiveProfitLock9499.validRequest(ts, reason))
            tick(1.5, 3)
            assertFalse(LiveProfitLock9499.validRequest(ts, reason))
            assertEquals(1, offers.size)
        }
    }
}
