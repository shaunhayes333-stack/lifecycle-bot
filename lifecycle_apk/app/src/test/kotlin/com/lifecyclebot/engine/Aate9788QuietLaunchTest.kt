package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9788 (R252) — a launch past its first ten minutes is read like an older coin: hardly traded, it waits. */
class Aate9788QuietLaunchTest {
    private val cd = ChartDirection9607
    private val min = 60_000L

    @Test fun onlyTheFirstTenMinutesStayWithTheProbation() {
        assertTrue("FMF3MKfn at 55 s", cd.firstTenMinutesOf9788(55_000L))
        assertTrue("2Ti4j41g at 395 s", cd.firstTenMinutesOf9788(395_000L))
        assertFalse("CLuLCwPt at 651 s is read", cd.firstTenMinutesOf9788(651_000L))
        assertFalse("BxhRFAin at 18 min is read", cd.firstTenMinutesOf9788(18 * min))
        assertFalse("unknown age: read, as before", cd.firstTenMinutesOf9788(null))
        assertEquals(10 * min, cd.QUIET_FROM_AGE_MS_9788)
    }

    @Test fun bxhrfainsLifeIsHardlyTradedOnTheSameLine() {
        // BxhRFAin: 6 prints in its life (5 s, 60 s, 10 min, 20 min, ...), bought at 18 min 24 s.
        val now = 1_104_000L
        val trades = listOf(5_000L, 60_000L, 600_000L, 1_100_000L)
        val minutes = cd.tradedMinutes9771(trades.size, trades, false, now)
        assertTrue(minutes in 0 until cd.TRADED_MINUTES_9771)
    }

    @Test fun wired() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue(s.contains("if (firstTenMinutes9788(ts, nowMs) || tapeTraded9771(ts.mint, nowMs)) return false"))
        // V5.0.9805 (R243 amended) — the same two facts, read through the pure rule the replay runs
        assertTrue(s.contains("if (!quietHolds9805(traded9771[ts.mint], nowMs, firstTenMinutes9788(ts, nowMs), tapeTraded9771(ts.mint, nowMs))) return null"))
        assertFalse(s.contains("if (launchHour9744(ts, nowMs) || tapeTraded9771"))
    }
}
