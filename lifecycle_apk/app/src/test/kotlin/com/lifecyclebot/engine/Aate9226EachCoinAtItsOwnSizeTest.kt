package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerTokenRank9144
import com.lifecyclebot.engine.truth.PerTokenRank9144.Scorer9144
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9226 — owner, 3 Dec 21:42: "buying the wrong waves again ... not grading per coin still on averages"; 13:50: "market
 * caps, token metrics". On his 21:42 files the lane's top fifth by the per-coin rank won under $100k and lost at $100k and
 * over on every lane-day; the live losses were EXPRESS at $145k-$171k and MOONSHOT at $159k. Each lane's top fifth is now
 * graded per cap band, and a band whose top fifth loses gives no STRONG verdict and no buy.
 */
class Aate9226EachCoinAtItsOwnSizeTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun capBands() {
        assertEquals(-1, PerTokenRank9144.capBand9226(Double.NaN))
        assertEquals(-1, PerTokenRank9144.capBand9226(0.0))
        // superseded by V5.0.9229 — the band under $30k is split at $10k: every index from $10k up moves up one
        assertEquals(1, PerTokenRank9144.capBand9226(29_999.0))
        assertEquals(2, PerTokenRank9144.capBand9226(30_000.0))
        assertEquals(2, PerTokenRank9144.capBand9226(74_800.0))
        assertEquals(3, PerTokenRank9144.capBand9226(144_900.0))
        assertEquals(4, PerTokenRank9144.capBand9226(300_000.0))
        assertEquals(4, PerTokenRank9144.capBand9226(10_400_000.0))
    }

    @Test fun aBandLosesOnItsOwnRecordOrOnTheMeasuredPrior() {
        assertEquals(-1, PerTokenRank9144.bandVerdict9226(40, -6.0, 2.0))
        assertEquals(1, PerTokenRank9144.bandVerdict9226(40, 9.0, 3.0))
        assertEquals(0, PerTokenRank9144.bandVerdict9226(40, -2.0, 2.0))
        assertEquals("too few to judge", 0, PerTokenRank9144.bandVerdict9226(29, -50.0, 1.0))
        // prior until the band has its own 30 top-fifth coins
        // superseded by V5.0.9229 — the prior bands are 3 ($100k-$300k) and 4 ($300k+); 0, 1 and 2 are under $100k
        assertTrue(PerTokenRank9144.bandLosesPure9226(3, 0, Double.NaN, Double.NaN))
        assertTrue(PerTokenRank9144.bandLosesPure9226(4, 12, 5.0, 1.0))
        assertFalse(PerTokenRank9144.bandLosesPure9226(0, 0, Double.NaN, Double.NaN))
        assertFalse(PerTokenRank9144.bandLosesPure9226(1, 0, Double.NaN, Double.NaN))
        assertFalse(PerTokenRank9144.bandLosesPure9226(2, 0, Double.NaN, Double.NaN))
        assertFalse(PerTokenRank9144.bandLosesPure9226(-1, 0, Double.NaN, Double.NaN))
        // its own record replaces the prior both ways
        assertFalse("a large band whose own top fifth is not losing reopens", PerTokenRank9144.bandLosesPure9226(3, 40, 1.0, 2.0))   // superseded by V5.0.9229 — band 3
        assertTrue("a small band whose own top fifth loses closes", PerTokenRank9144.bandLosesPure9226(0, 40, -8.0, 2.0))
    }

    @Test fun theTopFifthIsGradedPerBand() {
        // 200 coins: model score = i; small coins (even i) net +10, large coins (odd i) net -10
        val rows = (0 until 200).map { i -> doubleArrayOf(i.toDouble(), i.toDouble(), if (i % 2 == 0) 10.0 + (i % 3) else -10.0 - (i % 3), 5.0, if (i % 2 == 0) 20_000.0 else 150_000.0) }
        val st = PerTokenRank9144.bandStats9226(rows, Scorer9144.MODEL)
        // superseded by V5.0.9229 — $20k is band 1 ($10k-$30k), $150k band 3
        assertEquals(20, st[1][0].toInt()); assertEquals(20, st[3][0].toInt())
        assertTrue(st[1][1] > 9.0); assertTrue(st[3][1] < -9.0)
        assertEquals(0, st[0][0].toInt()); assertEquals(0, st[2][0].toInt()); assertEquals(0, st[4][0].toInt())
        val unread = PerTokenRank9144.bandStats9226(listOf(doubleArrayOf(1.0, 1.0, 1.0, 1.0)), Scorer9144.MODEL)
        assertEquals("rows without a cap are left out", 0, unread.sumOf { it[0].toInt() })
    }

    @Test fun wired() {
        val r = src("engine/truth/PerTokenRank9144.kt")
        val band = r.indexOf("val bandLoses = bandLoses9226(l, mcap9226)")
        assertTrue("the band is read before paper returns, so paper trades like live", band > 0 && band < r.indexOf("        if (!c.live) return d\n        val v = verdict9144"))
        assertTrue(r.contains("g.bands = bandStats9226(g.rows.values.toList(), g.lead)"))
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("snap.raw.ageMin, snap.raw.mcap)"))
        assertTrue(PerTokenRank9144.line9144().contains("capBandRefused9226="))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 331. Each coin graded at its own size (9226)"))
    }
}
