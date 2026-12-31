package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradeRing9958
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9960 (R620) — a coin the trade tape dropped or never kept is rebuilt from the trades this run holds of it outside the heap
 * (5.0.9955: HcweHz read NO_TAPE 258 times while the store held 765 of its prints).
 */
class Aate9960TapeFromRingTest {
    @After fun reset() { TradeRing9958.clearForTest9958() }

    @Test fun aCoinWithNoTapeReadsItsHeldTrades() {
        val now = System.currentTimeMillis()
        val mint = "Ring9960Mint" + now
        for (i in 0 until 12) TradeRing9958.add9958(mint, now - 120_000L + i * 5_000L, 1e-8 * (1 + i), 0.5, i % 4 != 3, "W$i", "s9960-$i", "PoolX")
        val got = TradeTape8100.onTape9737(mint) { q ->
            Triple(q.size, (0 until q.size).all { q.isSourceTimeKnownAt(it) && !q.isPriceOnlyAt(it) }, q.poolStrAt(0))
        }!!
        assertEquals(12, got.first)
        assertTrue(got.second)
        assertEquals("PoolX", got.third)
        assertEquals(now - 120_000L + 11 * 5_000L, TradeTape8100.onTape9737(mint) { it.lastAtMs() })
        assertNull(TradeTape8100.onTape9737("NeverHeld9960" + now) { it.size })
    }

    @Test fun thePrintBeingAddedIsNotCountedTwice() {
        val now = System.currentTimeMillis()
        val mint = "Ring9960Add" + now
        for (i in 0 until 4) TradeRing9958.add9958(mint, now - 60_000L + i * 1_000L, 1e-8, 0.2, true, "W", "a$i", "PoolY")
        // LaunchHour8628.trade files the print in the ring before the tape adds it
        TradeRing9958.add9958(mint, now - 10_000L, 2e-8, 0.3, false, "V", "a-new", "PoolY")
        TradeTape8100.note8100(mint, 2e-8, 0.3, false, now - 10_000L, "helius")
        assertEquals(5, TradeTape8100.onTape9737(mint) { it.size })
    }

    @Test fun theTapeAsksTheRingNotTheTable() {
        val tt = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradeTape8100.kt").readText()
        assertTrue(tt.contains("val q = tapes[mint] ?: hydrate9960(mint) ?: return null"))
        assertTrue(tt.contains("val n = TradeRing9958.held9960(mint, nowMs - KEEP_MS, s)"))
        val ring = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradeRing9958.kt").readText()
        assertTrue(ring.contains("fun held9960(mint: String, fromMs: Long, s: Scratch9958): Int = rowsHeld(mint, fromMs, s)"))
    }
}
