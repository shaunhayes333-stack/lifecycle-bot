package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitRead9398 as R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9398 — the tick profit lock reads "now" on the verified view its peak was ratcheted on; the tick reading only without one. */
class Aate9398TheLockReadsItsPeaksPriceTest {
    @Test fun thePick() {
        // OPSEC 11 Dec: tick +7, the verified mark -4.9
        assertEquals(-4.9, R.pick9398(7.0, -4.9, true), 0.0)
        assertEquals("no verified view: the tick", 7.0, R.pick9398(7.0, -4.9, false), 0.0)
        assertEquals("a NaN view is not a reading", 7.0, R.pick9398(7.0, Double.NaN, true), 0.0)
        assertTrue(R.statusLine9398().startsWith("lockRead9398{"))
    }

    @Test fun theWiring() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // V5.0.9465 supersedes the live lock's raw fallback: the same verified-now guarantee now also requires
        // a matching peak denominator and scopes the remembered floor to that window. thePick retains 9398 history.
        val i = b.indexOf("com.lifecyclebot.engine.truth.ExitRead9398.lockProfit9465(ts, pnlPctNow)")
        assertTrue(b.contains("val pnlPctNow = if (pos.isPaperPosition) pnlPctNow else profit9465?.pnlPct ?: Double.NaN"))
        assertTrue(b.contains("val peakPct = if (pos.isPaperPosition) peakPct else profit9465?.peakPct ?: Double.NaN"))
        assertTrue(b.contains("val floorKey7392 = profit9465?.comparisonKey"))
        assertTrue(i > 0)
        assertTrue("before the lock's floor and dispatch", i < b.indexOf("val doctrineOwns8769 = try { RunnerDoctrine8584") && i < b.indexOf("val pnlAtDispatch = pnlPctNow"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("ExitRead9398.statusLine9398()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9398."))
    }
}
