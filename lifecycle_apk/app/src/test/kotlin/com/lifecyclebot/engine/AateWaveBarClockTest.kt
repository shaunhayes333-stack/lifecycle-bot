package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.TradeTape8100.TapeBuf9652
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AateWaveBarClockTest {
    private val cd = ChartDirection9607
    private val epoch = 1_797_787_000_000L
    private val start = listOf(1 to 1.0, 2 to 1.0, 3 to 1.0)
    private val finish = listOf(41 to 1.18, 51 to 1.2)
    private val late = start + listOf(9 to 1.5, 11 to 1.05, 21 to 1.12, 31 to 1.14) + finish
    private val firstLeg = start + listOf(14 to 1.5, 19 to 1.1, 21 to 1.12, 31 to 1.14) + finish
    private val reset = start + listOf(9 to 1.5, 11 to 1.05, 21 to 1.3, 31 to 1.1) + finish

    private fun TapeBuf9652.tick(at: Long, price: Double) =
        insertOrdered(at, price, .25, true, false, 0, 1, at, 1.0, false, true)

    private fun tape(born: Long, path: List<Pair<Int, Double>>, origin: Long = born) =
        TapeBuf9652().apply {
            rememberRunBirth(origin)
            for ((sec, price) in path) tick(born + sec * 1_000L, price)
        }

    @Test fun launchOffsetCannotEraseAHighInventOneOrHideALowerHigh() {
        for (offset in listOf(0L, 1L, 1_000L, 4_999L, 5_000L, 8_000L, 9_999L)) {
            val born = epoch + offset
            val now = born + 52_000L
            for ((path, highs) in listOf(late to 1, firstLeg to 0, reset to 2)) {
                val q = tape(born, path)
                val r = cd.runOf9744(q, now)
                assertEquals(ChartDirection9607.Run9744(born + 3_000L, highs, highs == 2), r)
                assertNull(cd.waveWait9735(cd.waveOf9735(q, now, 60_000L, .8), .8))
                assertEquals(if (highs == 1) cd.SAME_RUN_REASON_9744 else null, cd.runWait9744(r, now))
                assertNull(cd.runWait9744(cd.runOf9744(q, born + 32_999L), born + 32_999L))
            }
        }
    }

    @Test fun clockSurvivesAnEvictedPartialBarAndItsVenueSnapshot() {
        val born = epoch + 5_000L
        for ((path, highs) in listOf(late to 1, firstLeg to 0, reset to 2)) {
            val q = tape(born, path)
            repeat(800) { i ->
                q.tick(born + 52_000L + i, 1.2)
                if (i >= 800 - path.size) {
                    assertEquals(ChartDirection9607.Run9744(born + 3_000L, highs, highs == 2),
                        cd.runOf9744(q, born + 53_000L))
                }
            }
        }
    }

    @Test fun unknownContradictedOrTooLateForThePrefixKeepsTheOriginalClock() {
        val born = epoch + 5_000L
        for (origin in listOf(0L, born + 2_000L)) {
            val q = tape(born, late, origin)
            assertEquals(0, cd.runOf9744(q, born + 52_000L).swingHighs)
            repeat(800) { q.tick(born + 52_000L + it, 1.2) }
            q.rememberRunBirth(born)
            assertEquals(0, cd.runOf9744(q, born + 53_000L).swingHighs)
        }
    }

    // Complete 1 s closes before the live buys, aate_hours_9597_1798280049506.
    // Each close is one controlled print. Only swing shape is tested here.
    @Test fun witnessedClosesSeparateEarlierLateRunsFromFirstLegs() {
        fun checkPath(t0: Long, born: Long, highs: Int, vararg bars: Pair<Int, Double>) {
            val q = tape(t0, bars.toList(), born)
            assertEquals(highs, cd.runOf9744(q, t0 + (bars.last().first + 1) * 1_000L).swingHighs)
        }
        // 210258 CdH3J7a and 211792 57t2zV2
        checkPath(1_798_267_356_000L, 1_798_267_356_000L, 1, 0 to 1.0046, 3 to 1.0069, 4 to 1.0309,
            13 to 1.0133, 14 to .95144, 21 to .91283, 48 to 1.1667)
        checkPath(1_798_047_776_000L, 1_798_047_776_000L, 1, 0 to .98778, 3 to 1.0054, 4 to 1.0011,
            5 to .98206, 8 to 1.2237, 13 to .98301, 22 to 1.1742, 23 to 1.3181, 24 to 1.3715, 38 to 1.2963, 40 to 1.3009)
        // 210797 5TmThPR and 212441 8sjsGHR. The latter was first seen 35 s after birth.
        checkPath(1_798_144_475_000L, 1_798_144_475_000L, 0, 0 to 1.0427, 1 to 1.1138, 4 to 1.1237,
            11 to 1.1067, 31 to 1.0994, 32 to 1.4646, 33 to 1.3959, 34 to 1.5368, 36 to 1.4164, 37 to 1.3736, 39 to 1.3417)
        checkPath(1_797_998_313_000L, 1_797_998_278_000L, 0, 0 to 1.0112, 11 to 1.032, 12 to 1.0222,
            14 to .95619, 15 to .95646, 16 to .95368, 18 to .95602, 19 to .97614, 66 to .88828,
            67 to .9142, 68 to .90971, 70 to .92089, 72 to .93092, 73 to .93453, 75 to .93846, 76 to .94205,
            77 to .93299, 78 to .92243, 83 to .91231, 84 to .98497, 85 to 1.0475, 87 to 1.0486, 88 to 1.0238,
            91 to 1.0056, 92 to 1.0076)
    }
}
