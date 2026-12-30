package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9888 (R501) — a full sale by another layer's trail or floor waits while a green live coin is above its own line (its
 * peak less its own R, or its last swing low). Gd4z3p, 29 Dec: peak +108 %, sold at +56 % by the live floor / rapid trail,
 * then +475 % over the buy. Whether that dip holds depends on the coin's own R, which this exit reads from its 10 s closes.
 */
class Aate9888OwnLineTrailTest {
    private val floor = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1798483163000_2"

    @Test fun aCoinThatSwingsWiderThanItsDipKeepsTheWinner() {
        // R 30 %: line = 2.08 x 0.70 - 1 = +45.6 %; at +56 % the floor and the rapid trail wait
        assertTrue(CoinExit9452.ownLineHolds9887(floor, 56.0, 108.0, 30.0, Double.NaN, 9))
        assertTrue(CoinExit9452.ownLineHolds9887("RAPID_TRAILING_STOP", 56.0, 108.0, 30.0, Double.NaN, 9))
    }

    @Test fun belowItsOwnLineTheTrailSellsAsBefore() {
        // R 20 %: line = 2.08 x 0.80 - 1 = +66.4 %; at +56 % the sale goes
        assertFalse(CoinExit9452.ownLineHolds9887(floor, 56.0, 108.0, 20.0, Double.NaN, 9))
        // its own last swing low above +56 % sells it too
        assertFalse(CoinExit9452.ownLineHolds9887("RAPID_TRAILING_STOP", 56.0, 108.0, 30.0, 60.0, 9))
    }

    @Test fun onlyOtherLayersTrailsWaitAndOnlyOnTheCoinsOwnData() {
        assertFalse("too few of its own closes", CoinExit9452.ownLineHolds9887(floor, 56.0, 108.0, 30.0, Double.NaN, 2))
        assertFalse("red", CoinExit9452.ownLineHolds9887("RAPID_TRAILING_STOP", -3.0, 108.0, 30.0, Double.NaN, 9))
        assertFalse(CoinExit9452.outsideTrail9887("COINEXIT_9452_STOP_FLOOR_TRAIL_R30_108PK_56PCT"))   // this exit's own trail
        assertFalse(CoinExit9452.outsideTrail9887("COINEXIT_9452_HARD_STOP_R30_-31PCT"))
        assertFalse(CoinExit9452.outsideTrail9887("DISTRIBUTION_SELL_9835_ALL_SELLERS_WIN_B84_S100"))
        assertFalse(CoinExit9452.outsideTrail9887("FUEL_FADE_SELL_9844_60S_X2.1_B12"))
        assertFalse(CoinExit9452.outsideTrail9887("CATASTROPHE_STOP"))
        assertFalse("doctrine trails keep their own check", CoinExit9452.outsideTrail9887("RUNNER_DOCTRINE_TRAIL_8630"))
        assertFalse(CoinExit9452.outsideTrail9887("RUNNER_HUNTER_TRAIL_9230"))
        for (r in listOf(floor, "RAPID_TRAILING_STOP", "RAPID_PEAK_LOCK_BREACH_4301_peak108_now56", "PEAK_CAPTURE_TRAIL_6394", "TRAILING_FLUID"))
            assertTrue(r, CoinExit9452.outsideTrail9887(r))
    }
}
