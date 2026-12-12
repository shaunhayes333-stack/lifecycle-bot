package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9451 — owner, 12 Dec: "it needs wins to be double the size of loses". Each shadow exit arm reports its payoff ratio. */
class Aate9451WinsTwiceTheLossesTest {
    @Test fun payoffIsAverageWinOverAverageLoss() {
        val p = S.payoff9451(doubleArrayOf(30.0, 10.0, -10.0, -10.0, -10.0, 0.0))
        assertEquals(6.0, p[0], 0.0)              // n
        assertEquals(2.0, p[1], 0.0)              // wins
        assertEquals(20.0, p[2], 1e-9)            // average win
        assertEquals(-7.5, p[3], 1e-9)            // average loss: a 0 close counts as a loss
        assertEquals(20.0 / 7.5, p[4], 1e-9)      // payoff
    }

    @Test fun theLiveJournalOf11To12DecMissesTheTarget() {
        // bot-exit wins averaged +7.0 % and losses -12.0 % (8 wins, 27 losses): payoff 0.58
        val v = DoubleArray(8) { 7.0 } + DoubleArray(27) { -12.0 }
        val p = S.payoff9451(v)
        assertEquals(7.0 / 12.0, p[4], 1e-9)
        assertFalse(S.meetsTarget9451(p, v.average()))
    }

    @Test fun anArmMeetsTheTargetOnlyWithEnoughClosesTwiceTheLossAndAPositiveMean() {
        val good = DoubleArray(25) { 40.0 } + DoubleArray(45) { -15.0 }            // payoff 2.67, mean +4.6
        assertTrue(S.meetsTarget9451(S.payoff9451(good), good.average()))
        val few = DoubleArray(10) { 40.0 } + DoubleArray(20) { -15.0 }             // n30 < 60
        assertFalse(S.meetsTarget9451(S.payoff9451(few), few.average()))
        val losing = DoubleArray(10) { 40.0 } + DoubleArray(60) { -15.0 }          // payoff 2.67 but mean negative
        assertFalse(S.meetsTarget9451(S.payoff9451(losing), losing.average()))
        val small = DoubleArray(50) { 10.0 } + DoubleArray(30) { -10.0 }           // positive mean, payoff 1
        assertFalse(S.meetsTarget9451(S.payoff9451(small), small.average()))
    }

    @Test fun emptyAndOneSidedRingsAreNotFabricated() {
        val none = S.payoff9451(DoubleArray(0))
        assertEquals(0.0, none[0], 0.0); assertTrue(none[4].isNaN())
        assertTrue(S.payoff9451(doubleArrayOf(-5.0, -10.0))[4].isNaN())
        assertTrue(S.payoff9451(doubleArrayOf(Double.NaN, 5.0))[4].isInfinite())
    }

    @Test fun theReportCarriesEveryArmsPayoff() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/HunterShadow9375.kt").readText()
        assertTrue(s.contains("payoff9451{\$payoff} payoff15m9451{\$payoff15}"))
        assertTrue(s.contains("internal const val PAYOFF_TARGET_9451 = 2.0"))
    }
}
