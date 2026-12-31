package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeliusSwapCandles7819
import com.lifecyclebot.engine.truth.TradeRing9958
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9966 (R625) — a coin's history is served from its held trades first; its gap is paid for once a run. */
class Aate9966SwapHistoryFromRingTest {
    private val now = 1_798_000_000_000L
    private val min = 60_000L
    @After fun reset() { TradeRing9958.clearForTest9958(); HeliusSwapCandles7819.resetForTest() }

    @Test fun heldTradesCoverTheWindowFromItsStartOrFromJustAfterBirth() {
        assertTrue(HeliusSwapCandles7819.covers9966(now - 31 * min, null, now))          // reach back past the 30 min window
        assertFalse(HeliusSwapCandles7819.covers9966(now - 10 * min, null, now))         // birth unknown, a 20 min gap
        assertTrue(HeliusSwapCandles7819.covers9966(now - 10 * min + 30_000L, now - 10 * min, now))   // from 30 s after birth
        assertFalse(HeliusSwapCandles7819.covers9966(now - 8 * min, now - 10 * min, now))           // 2 min after birth missing
        assertFalse(HeliusSwapCandles7819.covers9966(0L, now - 5 * min, now))             // nothing held
    }

    @Test fun theOldestHeldTradeIsTheRingsOwn() {
        TradeRing9958.add9958("Hist9966", now - 5 * min, 1e-8, 0.1, true, "W", "a")
        TradeRing9958.add9958("Hist9966", now - 40 * min, 1e-8, 0.1, true, "W", "b")
        assertEquals(now - 40 * min, TradeRing9958.oldestHeld9966("Hist9966"))
        assertEquals(0L, TradeRing9958.oldestHeld9966("None9966"))
        assertTrue(HeliusSwapCandles7819.ringCovers9966("Hist9966", now))
    }

    @Test fun thePaidReadAsksTheRingFirstAndMarksItsCoinPaid() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/HeliusSwapCandles7819.kt").readText()
        val accepted = src.substringAfter("fun requestAccepted8961(").substringBefore("val reservation = admission8386.reserve(")
        assertTrue(accepted.contains("if (ringCovers9966(mint, nowMs)) {"))
        assertTrue(src.contains("if (prints.isNotEmpty()) { if (paidOnce9966.size > 8_192) paidOnce9966.clear(); paidOnce9966.add(ts.mint) }"))
    }
}
