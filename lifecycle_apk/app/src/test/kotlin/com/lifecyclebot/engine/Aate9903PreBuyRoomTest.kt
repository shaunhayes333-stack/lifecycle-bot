package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9903 (R502) — a fresh buy's stop room comes from the coin's own trades before the buy, not from the first three quiet
 * 10 s closes after the fill (5.0.9902 live: Genie R1.03 sold at -1 % after 38 s, 20267 R3.13, PLAY R0.52, TRENCHES R0.10).
 */
class Aate9903PreBuyRoomTest {
    private val entry = 1_000_000L

    @Test fun eachTenSecondBarIsItsLastTradeAsGrossOfThePriceAtTheBuy() {
        // bars before the buy: 99, 96, 103, 101, 100 (the last trade before the buy is 100)
        val at = longArrayOf(entry - 41_000, entry - 39_000, entry - 31_000, entry - 22_000, entry - 12_000, entry - 2_000, entry + 1_000)
        val px = doubleArrayOf(99.0, 100.0, 96.0, 103.0, 101.0, 100.0, 130.0)
        val c = CoinExit9452.preCloses9903(at, px, at.size, entry)
        assertEquals(listOf(-1.0, -4.0, 3.0, 1.0, 0.0), c.map { Math.round(it * 10) / 10.0 })
    }

    @Test fun noTradeBeforeTheBuyMeansNoSeedAndNoInventedBars() {
        assertTrue(CoinExit9452.preCloses9903(longArrayOf(entry + 5), doubleArrayOf(1.0), 1, entry).isEmpty())
        // a 60 s gap is one close per traded bar, not six flat ones
        val c = CoinExit9452.preCloses9903(longArrayOf(entry - 70_000, entry - 5_000), doubleArrayOf(2.0, 1.0), 2, entry)
        assertEquals(2, c.size)
    }

    @Test fun theSeededRIsTheCoinsOwnWobbleNotTheFirstQuietCloses() {
        val post = listOf(-0.2, -0.1, -0.3)   // three quiet closes after the fill
        assertTrue(CoinExit9452.risk9832(post, Double.NaN) < 1.5)
        val pre = listOf(0.0, -4.0, 3.0, 1.0, -2.0, 2.5, 0.0)
        val r = CoinExit9452.risk9832(pre + post, Double.NaN)
        assertTrue("its own pre-buy pace: R $r", r >= 6.0)
    }
}
