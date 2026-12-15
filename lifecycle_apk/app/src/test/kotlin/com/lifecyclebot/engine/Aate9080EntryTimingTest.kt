package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.engine.truth.LaneGrade9077
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9080 — a live buy is timed from its coin's first decision and from when it was heard; a lane's admitted launches
 * are set out by age at the decision, and post-60 s entries that lose on the lane's own exit join the fixes.
 */
class Aate9080EntryTimingTest {
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aLiveFillIsTimedOnce() {
        val c = HeardClock9075
        c.resetForTest9075()
        try {
            val m = "FillMint${"0".repeat(32)}"
            c.heard9075(m, t0, "CREATE")
            c.decided9075(m, t0 + 3_000L, 0L)
            c.filled9080(m, t0 + 7_500L)
            c.filled9080(m, t0 + 60_000L)   // a second fill of the coin is not its entry
            c.filled9080("Untimed${"0".repeat(33)}", t0)
            val line = c.fillLine9080()
            assertTrue(line, line.contains("n=1 firstLaneDecision->fill p50=4.5s p90=4.5s heard->fill p50=7.5s p90=7.5s untimed=1"))
        } finally { c.resetForTest9075() }
        assertTrue(src("engine/TradeVerifier.kt").contains("HeardClock9075.filled9080(mint, System.currentTimeMillis())"))
        assertTrue(src("engine/TradePath9074.kt").contains("clock.fillLine9080()"))
    }

    @Test fun missingOrInvertedDiscoveryClockIsNeverAnInstantFill() {
        val c = HeardClock9075
        assertNull(c.discoveryFillSpans9564(t0, t0 + 5000L, t0 + 1L))
        assertNull(c.discoveryFillSpans9564(0L, t0 + 1L, t0 + 5000L))
        assertEquals(0L to 1L, c.discoveryFillSpans9564(t0, t0 + 1L, t0 + 1L))
    }

    @Test fun lateLaunchEntriesAreSetOutByAge() {
        val g = LaneGrade9077
        g.resetForTest9077()
        try {
            fun row(i: Int, age: Double) = "{\"t\":${t0 + i},\"horizonMs\":3600000,\"mint\":\"Age$i${"x".repeat(30)}pump\",\"lane\":\"SHITCOIN\"," +
                "\"admitted\":true,\"cost\":3,\"net\":1,\"age\":$age,\"reason\":\"NATIVE_READY\"}"
            val stop = listOf(t0 to 1.0, t0 + 30_000L to 0.85)        // -15 %: a stop
            val target = listOf(t0 to 1.0, t0 + 30_000L to 1.3)       // +30 %: the target
            for (i in 0 until 30) g.stamp9077(row(i, 2.0)) { stop.map { (t, p) -> t + i to p } }
            for (i in 30 until 40) g.stamp9077(row(i, 0.5)) { target.map { (t, p) -> t + i to p } }
            val line = g.statusLine9077()
            assertTrue(line, line.contains("launch<60s n10 +22.0") && line.contains("launch60s+ n30 -18.0"))
            val fixes = ArrayList<DiagnosisBrief8438.Fix8438>()
            g.fixes9080(fixes)
            assertEquals(1, fixes.size)
            assertTrue(fixes[0].text.startsWith("SHITCOIN's launch entries after 60 s lose"))
            assertFalse("29 is too few", g.lateEntriesLose9080(List(29) { -10.0 }))
        } finally { g.resetForTest9077() }
        assertTrue(src("engine/TradePath9074.kt").contains("LaneGrade9077.fixes9080(fixes)"))
    }
}
