package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitRegret7752
import com.lifecyclebot.engine.truth.RobustLabelRead8185
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9567BugHuntTest {

    @Test fun aCellWhoseLabelsBreakTheCapReadsSuspectEvenWhenItsMeanFits() {
        // BAND|BLUECHIP|MC_100K_1M shape: n1075, 21 % won, five labels near +15,455 %, the rest small: mean ~ +82 %.
        val n = 1075; val wins = 226
        val big = 5 * 15_455.0; val small = 221 * 10.0; val losses = 849 * -10.0
        val sum = big + small + losses
        val sumSq = 5 * 15_455.0 * 15_455.0 + 221 * 100.0 + 849 * 100.0
        assertFalse("the old mean test misses it", RobustLabelRead8185.outlierSuspect8185(n.toDouble(), sum, wins.toDouble(), 1_000.0))
        assertTrue(RobustLabelRead8185.beyondCap9567(n.toDouble(), sumSq, wins.toDouble(), 1_000.0))
        val r = RobustLabelRead8185.read8185("BAND|BLUECHIP|MC_100K_1M", n, sum, sumSq, wins)
        assertTrue(r.suspect)
        assertTrue("no proven edge from the broken labels", r.mean - 2.0 * r.stderr < 0.0)
    }

    @Test fun labelsInsideTheCapReadExactlyAsBefore() {
        val n = 100; val sum = 30 * 120.0 + 70 * -15.0; val sumSq = 30 * 120.0 * 120.0 + 70 * 225.0
        assertFalse(RobustLabelRead8185.beyondCap9567(n.toDouble(), sumSq, 30.0, 1_000.0))
        val r = RobustLabelRead8185.read8185("CELL|X|MC_LT10K", n, sum, sumSq, 30)
        assertFalse(r.suspect)
        assertEquals(sum / n, r.mean, 1e-9)
        assertFalse("total losses plus cost fit the bound", RobustLabelRead8185.beyondCap9567(10.0, 10 * 104.0 * 104.0, 0.0, 1_000.0))
    }

    @Test fun lowerCaseAndSymbolLedExitReasonsKeepTheirFamily() {
        assertEquals("BOT_SHUTDOWN", ExitRegret7752.family("bot_shutdown"))
        assertEquals("MANUAL", ExitRegret7752.family("manual"))
        assertEquals("RAPID_HARD_FLOOR_STOP", ExitRegret7752.family("🚨 RAPID_HARD_FLOOR_STOP"))
        assertEquals("TICK_PROFIT_LOCK", ExitRegret7752.family("TICK_PROFIT_LOCK_peak3_now1"))
        assertEquals("HARD_STOP", ExitRegret7752.family("COINEXIT_9452_HARD_STOP_R8_-9PCT"))
        assertEquals("UNKNOWN", ExitRegret7752.family(""))
        assertEquals("UNKNOWN", ExitRegret7752.family("123"))
    }
}
