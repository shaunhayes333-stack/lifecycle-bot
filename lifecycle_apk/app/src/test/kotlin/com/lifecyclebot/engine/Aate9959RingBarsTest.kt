package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.TapeCandles9291
import com.lifecyclebot.engine.truth.TradeRing9958
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9959 (R619) — a coin's minute bars built in Rust from its run outside the heap; SOL/USD by minute without boxing. */
class Aate9959RingBarsTest {
    private val min = 60_000L
    private val t0 = 1_798_000_000_000L / min * min
    @After fun reset() { TradeRing9958.clearForTest9958() }

    private data class T(val at: Long, val px: Double, val sol: Double, val venue: String, val sig: String)

    @Test fun barsFromTheRingAreTheBarsOfTheSameTradesBuiltByHand() {
        if (!NativeCore9765.loaded()) return
        val r = java.util.Random(9959)
        val trades = (0 until 900).map { i ->
            val at = t0 + r.nextInt(30 * 60_000)
            val venue = when { i % 97 == 0 -> ""; at / min % 7 == 3L && i % 2 == 0 -> "PoolB"; else -> "PoolA" }
            T(at, 1e-8 * (1.0 + r.nextInt(500) / 100.0), if (i % 53 == 0) 0.0 else 0.05 + r.nextInt(40) / 10.0, venue, "s$i")
        }
        for (t in trades) TradeRing9958.add9958("BarsMint", t.at, t.px, t.sol, true, "W", t.sig, t.venue)
        val got = TradeRing9958.bars9959("BarsMint", t0, t0 + 30 * min, TradeRing9958.Scratch9958(), LongArray(40 * 8))!!
        val byMinute = trades.filter { it.venue.isNotEmpty() && it.sol.toFloat() > 0f }.groupBy { it.at / min * min }.toSortedMap()
        assertEquals(byMinute.keys.toList(), got.map { it.at })
        for (b in got) {
            val ts = byMinute.getValue(b.at)
            if (ts.map { it.venue }.toSet().size > 1) { assertEquals("a minute on two venues", "", b.venue); continue }
            val order = ts.sortedBy { it.at }   // ties: arrival order, as the ring holds them (stable sort keeps it)
            assertEquals(order.first().venue, b.venue)
            assertEquals(order.first().px, b.open, 0.0)
            assertEquals(order.last().px, b.close, 0.0)
            assertEquals(order.maxOf { it.px }, b.high, 0.0)
            assertEquals(order.minOf { it.px }, b.low, 0.0)
            assertEquals(order.sumOf { it.sol.toFloat().toDouble() }, b.volumeSol, 1e-9)
            assertTrue("its last trade's transaction", TradeRing9958.sameTx9959(b.lastKey, order.last().sig))
            assertFalse(TradeRing9958.sameTx9959(b.lastKey, "someOtherSig"))
        }
    }

    @Test fun solUsdIsTheFirstRateOfItsMinuteAndNoOlderThanTwoMinutes() {
        val a = t0 + 10 * min
        TapeCandles9291.rate9959(a + 5_000L, 150.0)
        TapeCandles9291.rate9959(a + 30_000L, 151.0)   // the minute already has its rate (sol_usd's key is the minute)
        assertEquals(150.0, TapeCandles9291.rateAt9959(a + 59_000L)!!, 0.0)
        assertEquals(150.0, TapeCandles9291.rateAt9959(a + 2 * min)!!, 0.0)
        assertNull(TapeCandles9291.rateAt9959(a + 2 * min + 6_000L))   // older than 2 min
        assertNull(TapeCandles9291.rateAt9959(a))                        // nothing at or before
    }

    @Test fun theCandlesReadTheRingAndTheRateTableNotATreeMapAMinute() {
        val tc = File("src/main/kotlin/com/lifecyclebot/engine/truth/TapeCandles9291.kt").readText()
        assertTrue(tc.contains("TradeRing9958.bars9959(mint, start, end, ringScratch9959, ringOut9959)"))
        val lh = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchHour8628.kt").readText()
        assertTrue(lh.contains("TradeRing9958.add9958(mint, at, px, sol, buy, wallet.trim(), sig, venue)"))
        assertTrue(lh.contains("TapeCandles9291.rate9959(at, price)"))
    }
}
