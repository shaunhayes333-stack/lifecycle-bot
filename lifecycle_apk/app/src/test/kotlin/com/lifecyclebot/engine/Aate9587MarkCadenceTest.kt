package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MarkCadence9587
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9587 — the per-coin exit's "running" window follows the coin's own mark cadence (17 Dec journal, WEIGHTS). */
class Aate9587MarkCadenceTest {
    private fun win(vararg gaps: Long): Long {
        val g = LongArray(MarkCadence9587.GAPS_9587); gaps.forEachIndexed { i, v -> g[i % g.size] = v }
        return MarkCadence9587.windowMs9587(g, gaps.size, LongArray(MarkCadence9587.GAPS_9587))
    }

    @Test fun theWeightsCase() {
        // WEIGHTS (EXPRESS, 17 Dec): marks at 33 / 48 / 64 / 80 s after entry: gaps 15, 16, 16 s
        assertEquals(64_000L, win(15_000, 16_000, 16_000))
        // the structure stop asked 6 s after the 80 s mark and again later: inside the coin's own window, past the old 15 s
        assertTrue(86_000L - 80_000L <= win(15_000, 16_000, 16_000))
        assertTrue(80_000L + 16_500L - 80_000L > MarkCadence9587.MIN_MS_9587)
    }

    @Test fun aFastCurveCoinKeepsTheOld15Seconds() {
        assertEquals(MarkCadence9587.MIN_MS_9587, win(500, 600, 500, 700, 500))
    }

    @Test fun aCoinWhoseMarksStopIsStillReleased() {
        // adverse control: 2nZNHm3L-style gaps (78-143 s) cap at two minutes; a silent coin goes back to the other exits
        assertEquals(MarkCadence9587.MAX_MS_9587, win(78_000, 112_000, 143_000))
        assertTrue(MarkCadence9587.MAX_MS_9587 < 143_000L)
    }

    @Test fun underThreeGapsTheWindowIsTheDefault() {
        assertEquals(MarkCadence9587.UNKNOWN_MS_9587, win())
        assertEquals(MarkCadence9587.UNKNOWN_MS_9587, win(16_000, 16_000))
        assertEquals(MarkCadence9587.UNKNOWN_MS_9587, win(0, 0, 0))
    }

    @Test fun theRingKeepsTheLastEightGaps() {
        // twelve gaps: the first four (1 s) are overwritten by 16 s gaps
        assertEquals(64_000L, win(1_000, 1_000, 1_000, 1_000, 16_000, 16_000, 16_000, 16_000, 16_000, 16_000, 16_000, 16_000))
    }

    @Test fun wired() {
        val ce = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        assertTrue(ce.contains("if (running9456(st9587?.seenAt, now9587, st9587?.windowMs9587 ?: RUNNING_MS_9456)) {"))
        assertTrue(ce.contains("lastMarkMs != null && nowMs - lastMarkMs in 0L..maxOf(windowMs, RUNNING_MS_9456)"))
        assertTrue(ce.contains("st.windowMs9587 = com.lifecyclebot.engine.truth.MarkCadence9587.windowMs9587(st.gaps9587, st.gapN9587, st.gapScratch9587)"))
        assertTrue("the 15 s floor stays", ce.contains("internal const val RUNNING_MS_9456 = 15_000L"))
        assertTrue("integrity and catastrophe exits still pass first", ce.contains("if (passes9452(reason)) return null") && ce.contains("if (!ownsRunning9456(ts) && !pausedHolds9786(ts, reason)) return null"))
        assertTrue(ce.contains("ownCadenceKept9587="))
    }
}
