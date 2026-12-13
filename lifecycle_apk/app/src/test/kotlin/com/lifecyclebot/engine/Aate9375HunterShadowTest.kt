package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9375 — the hunter's shadow book: first-bar entry, every arm replayed at live costs, copy moments graded. */
class Aate9375HunterShadowTest {
    // bar = [t, open, high, low, close]
    private fun bar(t: Int, px: Double, hi: Double = px, lo: Double = px) = doubleArrayOf(t * 10.0, px, hi, lo, px)

    @Test fun liveCostsAreCharged() {
        assertEquals(((1.0 - 0.019) * 0.99 / (1.022 * 1.01) - 1.0) * 100.0, S.net9375(1.0, 1.0), 1e-9)
        assertTrue(S.net9375(1.0, 1.0) < -5.0)
    }

    @Test fun aRunnerIsKeptByTheWideTrailAndSoldByTheTight() {
        // flat, then +60 %, a 25 % dip, then +300 %
        val path = listOf(1.0, 1.0, 1.0, 1.6, 1.28, 1.2, 2.0, 3.0, 4.0, 4.0, 3.5).mapIndexed { i, p -> bar(i, p) }
        val r10 = S.exitPx9375(path, 1, S.EXITS[0])      // R10 gives back 15 %: out after the 1.6 -> 1.28 dip
        val a50 = S.exitPx9375(path, 1, S.EXITS[2])      // arm +50 give 30 %: rides
        assertTrue("R10 sold on the dip at ${r10}", r10 < 2.0)
        assertTrue("the wide trail rode the runner at ${a50}", a50 >= 3.5)
    }

    @Test fun everyArmIsReplayedOnTheSamePath() {
        val path = (0 until 20).map { bar(it, 1.0 + it * 0.1) }
        val r = S.replay9375(path, mapOf(1 to 4, 2 to 6), pickBar = 8)
        assertTrue(r[0][0].isFinite())                    // W+1 / R10
        assertTrue(r[5][0].isFinite() && r[6][0].isFinite()) // L35, L45
        assertTrue(r[7][0].isNaN() && r[8][0].isNaN())   // L60, L100 never crossed
        assertTrue(r[9][0].isFinite())                    // the pick
    }

    @Test fun copyMomentsAreGradedPerThresholdAndAge() {
        val path = (0 until 40).map { bar(it, 1.0 * Math.pow(1.08, it.toDouble())) }
        val c = S.copies9375(path)
        assertEquals(0, c[0]!!.first)                     // +25 % inside 2 minutes
        assertTrue(c[0]!!.second.isFinite())
        val flat = (0 until 40).map { bar(it, 1.0) }
        assertNull(S.copies9375(flat)[0])
    }

    @Test fun robustMeanAndArming() {
        val v = DoubleArray(40) { if (it == 0) 5_000.0 else -5.0 }
        assertTrue("one 50x does not decide the median of means", S.medianOfMeans(v) < 0.0)
        assertTrue(v.average() > 0.0)
        assertTrue(S.armed9375(60, 10.0, 4.0)); assertFalse(S.armed9375(59, 10.0, 1.0)); assertFalse(S.armed9375(80, 5.0, 3.0))
    }

    @Test fun theWiring() {
        val h = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
        assertTrue(h.contains("HunterShadow9375.grade9375(snap9375.first, snap9375.second, snap9375.third, c.mint)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("HunterShadow9375.statusLine9375()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("The hunter finishes its paper trade (9375)"))
    }

    @Test fun noCopyAfterAStopOrOnAnOldHigh() {
        val stopped=listOf(bar(0,1.0),bar(1,1.0),bar(2,.8),bar(3,2.0))
        assertEquals(-1,S.freshCopy9470(stopped,0))
        val wick=listOf(bar(0,1.0),bar(1,1.0),bar(2,1.21,hi=1.26))
        assertEquals(-1,S.freshCopy9470(wick,0))
        val cross=wick+bar(34,1.26)
        assertEquals(0,S.freshCopy9470(cross,0))
        assertEquals(-1,S.freshCopy9470(cross,1))
        val next=cross+bar(35,1.27)
        assertEquals(-1,S.freshCopy9470(next,0))
        assertEquals(2,S.copies9375(next+bar(36,1.27))[0]!!.first)
        assertNull(S.copies9375(cross+bar(38,1.27)+bar(39,1.27))[0])
    }
}
