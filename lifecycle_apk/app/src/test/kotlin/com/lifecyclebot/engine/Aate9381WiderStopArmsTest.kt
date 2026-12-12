package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9381 — wider-stop arms (ladder on a 30 % stop, half at 2x on 35 %, take-profit at 2x on 30 %) scored beside R10. */
class Aate9381WiderStopArmsTest {
    private fun bar(t: Int, px: Double) = doubleArrayOf(t * 10.0, px, px, px, px)
    private fun ex(n: String) = S.EXITS.first { it.name == n }

    @Test fun theNewArmsSitAfterTheOldOnesSoSavedBooksKeepTheirPlaces() {
        val names = S.EXITS.map { it.name }
        assertEquals(listOf("R10", "A25G25", "A50G30", "A100G35", "T10", "T20", "HOLD", "LAD45M15", "LAD25M20", "LAD45W30", "LAD50X2W35", "TP100W30", "PC9452"), names)   // V5.0.9452 — appended
    }

    @Test fun aRunnerThatDipsTwentyPercentFirstIsKeptByTheWiderStops() {
        // a 20 % dip before +25 %, then on to 3x, back to 2.5x by the hour's end
        val p = listOf(1.0, 1.0, 0.8, 0.82, 1.3, 1.6, 2.2, 3.0, 2.8, 2.5).mapIndexed { i, x -> bar(i, x) }
        val r10 = S.net9375(1.0, S.exitPx9375(p, 1, S.EXITS[0]))
        assertTrue("R10 is stopped out on the dip: $r10", r10 < -15.0)
        val lad = S.ladderNet9379(p, 1, ex("LAD45W30"))
        val tp = S.net9375(1.0, S.exitPx9375(p, 1, ex("TP100W30")))
        val half = S.ladderNet9379(p, 1, ex("LAD50X2W35"))
        assertTrue("ladder on a 30 % stop $lad", lad > 40.0)
        assertTrue("take-profit at 2x sells the next bar (3.0): $tp", tp > 150.0)
        assertTrue("half at 2x $half", half > 100.0)
    }

    @Test fun aCollapseStillStopsWhole() {
        val p = listOf(1.0, 1.0, 0.9, 0.75, 0.65, 0.5, 0.4).mapIndexed { i, x -> bar(i, x) }
        assertEquals(S.net9375(1.0, 0.5), S.ladderNet9379(p, 1, ex("LAD45W30")), 1e-9)
        assertEquals(S.net9375(1.0, 0.5), S.net9375(1.0, S.exitPx9375(p, 1, ex("TP100W30"))), 1e-9)
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9381."))
    }
}
