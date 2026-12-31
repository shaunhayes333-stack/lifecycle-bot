package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.TradeRing9958
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9958 (R618) — every coin's trades outside the heap; the Cortex reads a coin there, in Rust, instead of SQLite each time. */
class Aate9958TradeRingTest {
    private val t0 = 1_798_000_000_000L
    private val OUT = 19   // CoinCortex9926.OUT_9926
    @After fun reset() { TradeRing9958.clearForTest9958() }

    private fun feed(mint: String, n: Int, shuffle: Boolean = false): List<Int> {
        val order = (0 until n).toMutableList().also { if (shuffle) it.shuffle(java.util.Random(9958)) }
        for (i in order) TradeRing9958.add9958(mint, t0 + i * 1_000L, 1e-8 * (1.0 + 0.01 * (i % 37)), 0.1 + (i % 5) * 0.2, i % 3 != 0, "W${i % 23}", "sig$i")
        return order
    }

    @Test fun aCoinsTradesComeBackOldestFirstWhateverOrderTheyArrivedIn() {
        feed("RingMintA", 700, shuffle = true)   // past the 64 and 512 runs
        val s = TradeRing9958.Scratch9958()
        val n = TradeRing9958.rows9958("RingMintA", 0L, s)
        assertEquals(700, n)
        for (i in 0 until n) {
            assertEquals(t0 + i * 1_000L, s.t[i])
            assertEquals(1e-8 * (1.0 + 0.01 * (i % 37)), s.p[i], 0.0)
            assertEquals((0.1 + (i % 5) * 0.2).toFloat().toDouble(), s.sol[i], 0.0)
            assertEquals(if (i % 3 != 0) 1.toByte() else 0.toByte(), s.buy[i])
            assertEquals(TradeRing9958.walletId9958("W${i % 23}"), s.wid[i])
        }
        assertEquals(100, TradeRing9958.rows9958("RingMintA", t0 + 600_000L, s))   // only those at or after the asked time
        assertEquals(0, TradeRing9958.rows9958("NeverTraded9958", 0L, s))
    }

    @Test fun theSameTradeHeardTwiceIsHeldOnce() {
        feed("RingMintB", 50); feed("RingMintB", 50)
        val s = TradeRing9958.Scratch9958()
        assertEquals(50, TradeRing9958.rows9958("RingMintB", 0L, s))
        // a buy and a sell in one transaction are two trades, as the table's key (signature, side) has them
        TradeRing9958.add9958("RingMintB", t0 + 99_000L, 1e-8, 1.0, true, "X", "both")
        TradeRing9958.add9958("RingMintB", t0 + 99_000L, 1e-8, 1.0, false, "Y", "both")
        assertEquals(52, TradeRing9958.rows9958("RingMintB", 0L, s))
    }

    @Test fun aCoinPastItsLargestRunKeepsItsNewestTrades() {
        val max = 16_384
        for (i in 0 until max + 10) TradeRing9958.add9958("RingMintC", t0 + i * 10L, 1e-8, 0.5, true, "W", "c$i")
        TradeRing9958.add9958("RingMintC", t0 - 5L, 1e-8, 0.5, true, "W", "older")   // older than all it holds: not kept
        val s = TradeRing9958.Scratch9958()
        assertEquals(max, TradeRing9958.rows9958("RingMintC", 0L, s))
        assertEquals(t0 + 10 * 10L, s.t[0])
        assertEquals(t0 + (max + 9) * 10L, s.t[max - 1])
    }

    @Test fun rustReadsTheCoinInPlaceExactlyAsItReadsTheSameRowsHandedToIt() {
        if (!NativeCore9765.loaded()) return
        feed("RingMintD", 300, shuffle = true)
        val now = t0 + 300_000L
        val s = TradeRing9958.Scratch9958()
        val tableA = IntArray(2 * 4096); val fbA = ByteArray(4096); val a = DoubleArray(OUT)
        var kotlinUsed = false
        val va = TradeRing9958.coinRead9958("RingMintD", t0 + 60_000L, now, s, tableA, fbA, a) { _, _, _, _, _, _ -> kotlinUsed = true; -9 }
        assertFalse("read in place, not through the copy", kotlinUsed)
        val n = TradeRing9958.rows9958("RingMintD", t0 + 60_000L, s)
        assertEquals(240, n)
        val tableB = IntArray(2 * 4096).also { it.fill(Int.MIN_VALUE) }; val b = DoubleArray(OUT)
        val vb = NativeCore9765.coinRead(s.t, s.p, s.sol, s.buy, s.wid, n, now, tableB, ByteArray(4096), b)
        assertEquals(vb, va)
        for (i in a.indices) assertEquals("value $i", java.lang.Double.doubleToLongBits(b[i]), java.lang.Double.doubleToLongBits(a[i]))
    }

    @Test fun theTapeFeedsTheRingAndTheCortexNoLongerAsksSqliteEachRead() {
        val lh = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchHour8628.kt").readText()
        assertTrue(lh.contains("TradeRing9958.add9958(mint, at, px, sol, buy, wallet.trim(), sig, venue)"))
        val cx = File("src/main/kotlin/com/lifecyclebot/engine/truth/CoinCortex9926.kt").readText()
        assertFalse(cx.contains("CoinTrades9914.read9914("))
        assertTrue(cx.contains("TradeRing9958.coinRead9958(mint, nowMs - LOOKBACK_MS_9926"))
        assertTrue(cx.contains("TradeRing9958.rows9958(p.mint, p.atMs + 1, scratch)"))
    }
}
