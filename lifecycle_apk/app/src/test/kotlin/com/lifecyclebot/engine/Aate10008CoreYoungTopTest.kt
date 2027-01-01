package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as cd
import com.lifecyclebot.engine.truth.WinnerMemory9987 as wm
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.10008 (R415) — owner 1 Jan, "build bith": CORE waits on a coin under 10 minutes old at its own top until its flow minute
 * holds the bar of SOL bought, learned from CORE's own closes of such coins and starting at 8 SOL. Each coin on its own buy read.
 */
class Aate10008CoreYoungTopTest {
    private fun wave(buys: Int, buySol: Double, sellSol: Double) = cd.Wave9735(buys, buySol, sellSol, 1.0, Double.NaN)
    private fun min(m: Double) = (m * 60_000.0).toLong()
    private fun core(ageMin: Double, high: Double, buys: Int, bought: Double, sold: Double, bar: Double = wm.CORE_BAR_START_10008) =
        cd.coreYoungTopWait10008("CORE", min(ageMin), high, wave(buys, bought, sold), bar)

    @Test fun theProtectedWinnersBuyAndTheThinYoungLosersWait() {
        assertNull("JDwf31 +85.5 %", core(3.3, 1.00, 15, 14.14, 9.01))
        assertNull("Ho6Q8Q +14.3 %", core(7.2, 1.00, 8, 8.07, 3.91))
        assertEquals("EcWZCR -7.0 %", cd.CORE_THIN_YOUNG_TOP_REASON_10008, core(0.0, 1.00, 7, 2.38, 0.0))
        assertEquals("6QQwDT -21.6 %", cd.CORE_THIN_YOUNG_TOP_REASON_10008, core(5.65, 1.00, 16, 5.53, 1.66))
        assertNull("TaPQ4u -7.4 %: 0.84 of its high is not its top", core(0.0, 0.84, 44, 27.15, 24.35))
        assertNull("J3DRmM -7.2 %: 19 minutes old", core(19.0, 0.92, 5, 0.72, 0.0))
    }

    @Test fun onlyAYoungCoreCoinAtItsReadTopWithItsWaveRead() {
        val w = wave(3, 1.0, 0.0)
        assertNull("another lane", cd.coreYoungTopWait10008("MOONSHOT", min(1.0), 1.0, w, 8.0))
        assertNull("birth unread", cd.coreYoungTopWait10008("CORE", null, 1.0, w, 8.0))
        assertNull("10 minutes or older", cd.coreYoungTopWait10008("CORE", cd.YOUNG_MS_10008, 1.0, w, 8.0))
        assertNull("height unread", cd.coreYoungTopWait10008("CORE", min(1.0), Double.NaN, w, 8.0))
        assertNull("wave unread: R414 owns it", cd.coreYoungTopWait10008("CORE", min(1.0), 1.0, null, 8.0))
        assertEquals(cd.CORE_THIN_YOUNG_TOP_REASON_10008, cd.coreYoungTopWait10008("core", min(1.0), 0.95, w, 8.0))
        assertEquals("the admission keeps it", cd.CORE_THIN_YOUNG_TOP_REASON_10008, cd.executionChartWait9882(cd.CORE_THIN_YOUNG_TOP_REASON_10008))
        assertEquals(cd.CORE_THIN_YOUNG_TOP_REASON_10008, cd.Note(1L, "read", null, coreWait10008 = cd.CORE_THIN_YOUNG_TOP_REASON_10008).wait)
    }

    @Test fun theBarLearnsFromCoresOwnClosesAndNeverHoldsARecordedWinner() {
        assertEquals("nothing learned yet", 8.0, wm.learnedBar10008(emptyList()), 1e-9)
        assertEquals("no winner yet", 8.0, wm.learnedBar10008(listOf(2.38 to false)), 1e-9)
        // JDwf31 and Ho6Q8Q won; 6QQwDT and EcWZCR lost: halfway between 5.53 and 8.07
        val bar = wm.learnedBar10008(listOf(14.14 to true, 8.07 to true, 5.53 to false, 2.38 to false))
        assertEquals(6.8, bar, 1e-9)
        assertNull("Ho6Q8Q still buys", core(7.2, 1.00, 8, 8.07, 3.91, bar))
        assertEquals("6QQwDT still waits", cd.CORE_THIN_YOUNG_TOP_REASON_10008, core(5.65, 1.00, 16, 5.53, 1.66, bar))
        assertEquals("a winner under the start lowers the bar to it", 5.0, wm.learnedBar10008(listOf(5.0 to true, 9.0 to false)), 1e-9)
        assertEquals(20.0, wm.learnedBar10008(listOf(40.0 to true, 30.0 to false)), 1e-9)
    }

    @Test fun theSamplesAreLiveCoreClosesOfYoungCoinsAtTheirTop() {
        fun coin(lane: String, age: Double, high: Double, bought: Double, net: Double, source: String = "LIVE") = wm.Coin9987(
            "M${lane}${age}${net}", lane, "", 1L, wm.print9987("high=%.2f wave9735=5b/%.2f/0.00SOL".format(java.util.Locale.US, high, bought), ageMin = age),
            "", source, closedAtMs = 2L, netPct = net)
        val s = wm.coreSamples10008(listOf(coin("CORE", 3.3, 1.0, 14.14, 85.5), coin("CORE", 0.0, 1.0, 2.38, -7.0),
            coin("CORE", 19.0, 1.0, 1.0, -5.0), coin("CORE", 2.0, 0.84, 1.0, -5.0), coin("MOONSHOT", 1.0, 1.0, 1.0, -5.0),
            coin("CORE", 1.0, 1.0, 1.0, -5.0, "PAPER")))
        assertEquals(2, s.size)
        assertEquals(14.14, s[0].first, 1e-6); assertTrue(s[0].second)
        assertEquals(2.38, s[1].first, 1e-6); assertFalse(s[1].second)
    }
}
