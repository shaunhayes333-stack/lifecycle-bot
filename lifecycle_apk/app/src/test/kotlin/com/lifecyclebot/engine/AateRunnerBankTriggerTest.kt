package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.sell.SellExecutionLocks
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class AateRunnerBankTriggerTest {
    @Test fun aNewHighCannotCancelTheSelectedQuarterWhileItQueuesOrBuilds() {
        val mint = "Bank_${System.nanoTime()}"
        val start = System.currentTimeMillis() - 8_000L
        val ts = TokenState(mint, symbol = "BANK", position = Position(qtyToken = 100.0, entryPrice = 1.0,
            costSol = 1.0, entryTime = start - 120_000L, tradingMode = "MOONSHOT", isPaperPosition = false,
            positionId = "LIVE:$mint", entryLiquidityUsd = 1_000_000.0), lastLiquidityUsd = 1_000_000.0)
        val offers = mutableListOf<String>()
        LiveProfitFixture9465(ts).use { fixture ->
            fun climb(ms: Long, net: Double) {
                val now = start + ms
                fixture.mark(net, atMs = now)
                val p = PositionDisplayTruth8078.rapidProfit9499(ts, now)!!
                LiveProfitLock9499.offer(ts, p, now) { _, fraction, reason ->
                    assertEquals(0.25, fraction, 0.0)
                    assertTrue(RunnerBank9499.bank(reason))
                    offers.add(reason)
                }
            }
            climb(0L, 30.0)
            val first = offers.single()
            assertTrue(ExitTruthArbiterLive8144.admitTranche8144(ts, first, start))
            try {
                climb(3_100L, 34.0)
                assertEquals("the worker is queued", listOf(first), offers)
                assertTrue(RunnerBank9499.valid(ts, first, 0.25, 25_000_000L))
                assertTrue(SellExecutionLocks.tryAcquire(mint))
                val stamp = SellExecutionLocks.acquiredAtMs(mint)!!
                try {
                    ExitTruthArbiterLive8144.releaseTranche8144(mint, first)
                    climb(6_400L, 38.0)
                    assertEquals("the worker holds its own lock", listOf(first), offers)
                    assertTrue(RunnerBank9499.beforeSend(ts, first, 0.25, stamp, 25_000_000L))
                } finally {
                    SellExecutionLocks.releaseOwned7835(mint, stamp)
                }
            } finally {
                ExitTruthArbiterLive8144.releaseTranche8144(mint, first)
            }
            climb(6_500L, 39.0)
            assertEquals("the unsent quarter can retry immediately after release", 2, offers.size)
            assertFalse(RunnerBank9499.valid(ts, first, 0.25))
            assertTrue(RunnerBank9499.valid(ts, offers.last(), 0.25))
            fixture.confirmQuarter9499()
            assertFalse(RunnerBank9499.valid(ts, offers.last(), 0.25))
        }
    }

    @Test fun retriesKeepTheOriginalAgeLotAndPriceControls() {
        val b = RunnerBank9499.ClimbOffers()
        val key = "mint|lot|entry|gen|1"
        val t = 50_000L
        assertTrue(b.reserve(key, t, t) { false })
        assertFalse(b.reserve(key, t + 2_999L, t + 3_000L) { false })
        assertFalse(b.reserve(key, t + 3_000L, t + 3_000L) { true })
        assertTrue(b.due(key, t, t + 4_000L, t + 4_000L, 25.0, 25.0))
        assertFalse(b.due(key + "2", t, t, t, 40.0, 25.0))
        assertFalse(b.due(key, t, t - 1L, t, 40.0, 25.0))
        assertFalse(b.due(key, t, t + 1L, t, 40.0, 25.0))
        assertFalse(b.due(key, t, t, t, 24.9, 25.0))
        assertFalse(b.due(key, t, t + 15_001L, t + 15_001L, 40.0, 25.0))
        assertFalse(b.reserve(key, t + 3_500L, t + 20_000L) { false })
        assertFalse(b.reserve(key, t + 3_500L, t + 3_499L) { false })
    }

    @Test fun evictionRemovesOnlyExpiredProofs() {
        val b = RunnerBank9499.ClimbOffers(2)
        assertTrue(b.reserve("older", 1_000L, 1_000L) { false })
        assertTrue(b.reserve("active", 15_000L, 15_000L) { false })
        assertFalse(b.reserve("next", 16_000L, 16_000L) { false })
        assertTrue(b.reserve("next", 16_001L, 16_001L) { false })
        assertTrue(b.due("active", 15_000L, 16_001L, 16_001L, 30.0, 25.0))
    }

    @Test fun concurrentOffersReserveOneTrigger() {
        val b = RunnerBank9499.ClimbOffers()
        val gate = CountDownLatch(1)
        val claimed = AtomicInteger()
        val workers = List(8) { thread {
            gate.await()
            if (b.reserve("exactLot", 4_000L, 4_000L) { false }) claimed.incrementAndGet()
        } }
        gate.countDown()
        workers.forEach { it.join() }
        assertEquals(1, claimed.get())
    }
}
