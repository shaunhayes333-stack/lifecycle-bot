package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import com.lifecyclebot.engine.truth.RunCapture9513
import org.junit.Assert.*
import org.junit.Test

class Aate9886SustainedFloorTest {
    private val fee = 0.5412596738675379
    private val top = 8.183466288635248
    private val floor = 5.50869397346655

    private fun runner(points: List<Pair<Long, Double>>, withFee: Boolean = true): List<Pair<Long, String>> {
        val mint = "floorTest${System.nanoTime()}"
        val start = System.currentTimeMillis() - points.last().first - 100L
        val lot = Position(qtyToken = 100.0, entryPrice = 1.0, costSol = 0.05, entryTime = start,
            tradingMode = "SHITCOIN", isPaperPosition = false, positionId = "LIVE:$mint", entryLiquidityUsd = 1_000_000.0)
        val ts = TokenState(mint, symbol = "TEST", position = lot, lastPrice = 1.0,
            lastPriceUpdate = start, lastLiquidityUsd = 1_000_000.0)
        val sent = mutableListOf<Pair<Long, String>>()
        LiveProfitFixture9465(ts).use { f ->
            if (withFee) assertEquals(C.MutateResult.APPLIED, C.bookAppFee8418("fee:$mint", lot.positionId, lot.costSol * fee / 100))
            for ((ms, net) in points) {
                val at = start + ms
                f.mark(net, atMs = at)
                val p = P.rapidProfit9499(ts, at)!!
                assertEquals(net, p.pnlPct, 1e-8)
                LiveProfitLock9499.offer(ts, p, at) { _, fraction, reason ->
                    assertEquals(1.0, fraction, 0.0)
                    assertTrue(LiveProfitLock9499.isLock(reason))
                    sent.add(ms to reason)
                }
            }
            if (sent.isNotEmpty()) assertTrue(LiveProfitLock9499.validRequest(ts, sent.last().second))
        }
        return sent
    }

    @Test fun matureRunnerGivesBackAfterSustainedGainWhileStillAboveEntryCosts() {
        // Time since entry and sale estimate on the unchanged principal.
        val marks = listOf(119843L to top, 123162L to 6.15, 130249L to 6.69, 142835L to 5.68,
            151038L to 5.64, 161658L to 7.31, 173632L to 6.68, 185822L to 6.81, 200760L to 6.40,
            207340L to 6.02, 207722L to 4.673871905262219)
        val old = GreenFloor8363.floor8370(top, fee)
        assertEquals(1.041259673867538, old, 1e-10)
        assertTrue(marks.all { it.second > old })
        assertEquals(floor, GreenFloor8363.sustainedLevel9886(top, fee), 1e-10)
        val sale = runner(marks).single()
        assertEquals(207722L, sale.first)
        assertFalse(sale.second.endsWith(RunCapture9513.RED_9513))
        assertTrue(runner(marks, withFee = false).isEmpty())
    }

    @Test fun shortSpikeUnarmedPartialAndUpperRatchetDoNotGetThisIncrease() {
        assertTrue(runner(listOf(6_000L to top, 20_000L to 7.0, 23_000L to 3.0)).isEmpty())
        assertTrue(runner(listOf(90_000L to top, 99_999L to 6.0, 100_000L to 4.0)).isEmpty())
        for ((peak, cost) in listOf(5.3 to fee, top to Double.NaN, top to 0.0, top to 2.0, 20.0 to fee, 64.6 to fee))
            assertTrue(GreenFloor8363.sustainedLevel9886(peak, cost).isNaN())
    }

    @Test fun aRedNetStillSellsAndNamesTheEntryCostLoss() {
        val sale = runner(listOf(90_000L to top, 91_000L to 0.3)).single()
        assertTrue(sale.second.endsWith(RunCapture9513.RED_9513))
        assertEquals(91000L, sale.first)
    }

    @Test fun triggerAndProofUseTheSameQuoteAgeAndLotClock() {
        val book = ProfitFloorBook9499()
        val key = "mint|lot|entry|1|1"
        fun tick(at: Long, value: Double, age: Long = 0L, held: Boolean = true, k: String = key, level: Double = floor) =
            book.observe(k, at, at + age, value, top, 1.04, 3000L, held, level)
        tick(1000, top)
        tick(1000, top, 10000)
        tick(11000, 7.0, 20001)
        tick(11000, 7.0, 5001, held = false)
        tick(12000, 7.0, k = "mint|lot|entry|1|2")
        assertEquals(1.04, book.saved(key)!!, 0.0)
        tick(13000, 5.0)
        tick(14000, 7.0)
        tick(34001, 7.0)
        tick(40000, 7.0, held = false)
        tick(44001, 7.0)
        tick(53000, 7.0, level = floor + 0.1)
        assertEquals(1.04, book.saved(key)!!, 0.0)
        assertNull(tick(63000, 7.0, 6000, level = floor + 0.1))
        assertEquals(floor + 0.1, book.saved(key)!!, 0.0)
        assertEquals(70000L, tick(70000, 4.7))
        assertTrue(book.stillDue(key, 70000, 70000, 76000, 4.7, heldQuote = true))
        assertFalse(book.stillDue(key, 70000, 70000, 76000, 4.7))
        assertNull(tick(77000, 6.1))
        assertFalse(book.stillDue(key, 70000, 77000, 77000, 6.1, heldQuote = true))
    }
}
