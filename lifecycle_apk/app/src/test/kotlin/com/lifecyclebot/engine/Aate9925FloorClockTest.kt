package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9925 (R507) — a floor sale's sell row says how late its floor saw the coin's fall (UXK6kw, 5.0.9902 live). */
class Aate9925FloorClockTest {
    @Test fun theClockReadsFromTheCoinsOwnMarks() {
        val c = LiveProfitLock9499.FloorClock9925(firstRedMarkMs = 1_000L, prevMarkMs = 4_000L, triggerMarkMs = 9_000L, saleMs = 9_400L)
        assertEquals("floorClock9925{firstRedMark->sale=8400ms markGap=5000ms triggerMarkAge=400ms}", c.line())
        assertEquals("floorClock9925{firstRedMark->sale=- markGap=- triggerMarkAge=0ms}", LiveProfitLock9499.FloorClock9925(0L, 0L, 5L, 5L).line())
    }

    @Test fun theSellRowCarriesIt() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecTrace9087.kt").readText()
        assertTrue(src.contains("} + \"}\" + bankMarkLine(l) + floorClock9925(l) else \"\") +"))
        val lock = File("src/main/kotlin/com/lifecyclebot/engine/LiveProfitLock9499.kt").readText()
        assertTrue(lock.contains("noteClock10001(ts.mint, FloorClock9925(firstRed9925 ?: 0L, prevFresh9513 ?: 0L, p.markAtMs, now))"))   // V5.0.10001 keeps each sale's clock
    }
}
