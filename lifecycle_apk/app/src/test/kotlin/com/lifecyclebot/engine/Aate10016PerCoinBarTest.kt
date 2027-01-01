package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as cd
import com.lifecyclebot.engine.truth.WinnerMemory9987 as wm
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.10016 (R419) — owner 1 Jan 19:00: "shouldn't it be fluid per coin". The minimum buying at a coin's top is 5 SOL at most,
 * and less for a coin whose size has live winners bought on less. Each coin on its own size.
 */
class Aate10016PerCoinBarTest {
    private fun coin(mint: String, net: Double, bought: Double?, capUsd: Double, source: String = "LIVE", at: Long = 1_000L) = wm.Coin9987(
        mint, "SHITCOIN", "", at, wm.print9987(if (bought == null) "" else "high=1.00 wave9735=2b/%.3f/0.00SOL".format(java.util.Locale.US, bought), mcapUsd = capUsd),
        "", source, closedAtMs = 2_000L, netPct = net)

    @Test fun aCoinIsAskedForNoMoreThanAWinnerOfItsSizeHad() {
        val w = wm.winnerBuys10016(listOf(coin("THIN", 16.0, 0.344, 6_000.0), coin("BIG", 105.7, 17.25, 40_000.0),
            coin("LOST", -4.0, 0.05, 6_000.0), coin("PAPR", 50.0, 0.05, 6_000.0, "PAPER")))
        assertEquals(2, w.size)
        assertEquals(0.344, wm.sizeBar10016(w, 8_000.0, 5.0), 1e-3)
        assertTrue("the winner's own buy passes", 0.344 >= wm.sizeBar10016(w, 6_000.0, 5.0))
        assertEquals("never above 5", 5.0, wm.sizeBar10016(w, 40_000.0, 5.0), 1e-9)
        assertEquals("no winner of this size", 5.0, wm.sizeBar10016(w, 200_000.0, 5.0), 1e-9)
        assertEquals("cap unread", 5.0, wm.sizeBar10016(w, 0.0, 5.0), 1e-9)
    }

    @Test fun theSizeAndTheWaveOfOneBuyAreJoinedFromTheirTwoRows() {
        val w = wm.winnerBuys10016(listOf(coin("A", 18.3, 1.517, Double.NaN), coin("A", 18.3, null, 7_000.0, "JOURNAL"),
            coin("B", 10.0, 2.0, Double.NaN), coin("B", 10.0, null, 7_000.0, "JOURNAL", at = 5_000_000L)))
        assertEquals(1, w.size)
        assertEquals(7_000.0, w[0].first, 1.0)
        assertEquals(1.517, w[0].second, 1e-3)
    }

    @Test fun theWaitUsesTheCoinsOwnBar() {
        val wave = cd.Wave9735(2, 1.0, 0.0, 1.0, Double.NaN)
        assertEquals(cd.THIN_TOP_REASON_10015, cd.thinTopWait10015("SHITCOIN", null, 1.0, wave, 5.0))
        assertNull("a winner of this size had 0.34", cd.thinTopWait10015("SHITCOIN", null, 1.0, wave, 0.344))
    }
}
