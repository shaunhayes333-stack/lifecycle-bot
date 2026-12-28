package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DistributionExit9835 as D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9835 (R291) — the heaviest even window after a 3x run sells half; sellers winning outright sell all. */
class Aate9835DistributionExitTest {
    private fun w(i: Int, b: Double, s: Double, px: Double, lo: Double = px, hi: Double = px) = D.Window9835(i * 30_000L, b, s, px, lo, hi)

    @Test fun orbitcoinShape() {
        val run = listOf(w(0, 5.0, 2.0, 1.0), w(1, 20.0, 8.0, 3.0), w(2, 40.0, 20.0, 9.0, hi = 16.9))
        assertNull("still buyers, not even", D.distribution9835(run))
        assertEquals(0.5, D.distribution9835(run + w(3, 84.0, 80.0, 12.0))!!.first, 0.0)          // sold >= 90 % of bought
        assertEquals("ALL_SELLERS_WIN", D.distribution9835(run + w(3, 84.0, 100.0, 12.0))!!.second) // ORBITCOIN 84 / 100
    }

    @Test fun onlyAfterARunAndOnlyTheHeaviestWindow() {
        assertNull("no 3x run", D.distribution9835(listOf(w(0, 5.0, 2.0, 1.0), w(1, 50.0, 60.0, 1.5))))
        val run = listOf(w(0, 5.0, 2.0, 1.0), w(1, 200.0, 20.0, 4.0))
        assertNull("not the heaviest", D.distribution9835(run + w(2, 60.0, 70.0, 3.5)))
    }

    @Test fun windowsCloseOnTheTapeAndTheOpenWindowWaits() {
        val at = longArrayOf(1_000, 2_000, 31_000, 61_000); val sol = doubleArrayOf(1.0, 2.0, 3.0, 4.0)
        val buy = booleanArrayOf(true, false, true, true); val px = doubleArrayOf(1.0, 1.1, 1.2, 1.3)
        val ws = D.windows9835(at, sol, buy, px, 4, 75_000)
        assertEquals(2, ws.size)
        assertEquals(1.0, ws[0].buySol, 0.0); assertEquals(2.0, ws[0].sellSol, 0.0); assertEquals(1.1, ws[0].closePx, 0.0)
        assertTrue(CoinExit9452.passes9452("DISTRIBUTION_SELL_9835_HALF_EVEN_B84_S80"))
        assertTrue(LifecycleHold8065.passes8065("DISTRIBUTION_SELL_9835_ALL_SELLERS_WIN_B84_S100"))
    }
}
