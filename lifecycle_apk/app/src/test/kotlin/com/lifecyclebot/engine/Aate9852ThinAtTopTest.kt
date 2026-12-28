package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartDirection9607.Wave9735
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * V5.0.9852 / 9853 (R311) — SPEED and UMBERFINCH, bought at their own highs on thin buying. At its high a buy needs the wave to
 * buy at the coin's OWN pace and with its OWN buyer balance (no fixed SOL or ratio: each coin on its own scale).
 */
class Aate9852ThinAtTopTest {
    private val thin = ChartDirection9607.THIN_AT_TOP_REASON_9852

    @Test fun speedAtItsHighBuyingFarUnderItsOwnPaceWaits() {
        // +64 s, x26.5, at its own high: the creator's 85.01 SOL in the first second sets the coin's own pace (~80 SOL a minute);
        // the minute before the buy bought 0.29 SOL and sold nothing.
        val w = Wave9735(4, 0.29, 0.0, 1.0, 0.5, lifeBuySol = 85.30, lifeSellSol = 0.0, lifeSpanMs = 64_000L, flowMs = 60_000L)
        assertEquals(thin, ChartDirection9607.waveWait9735(w, lifeShare = 1.0))
        assertEquals(thin, ChartDirection9607.verdict9805(null, null, w, 1.0))
    }

    @Test fun aBigCoinAndASmallCoinAreEachHeldToTheirOwnPace() {
        // the same 2 SOL wave passes on a coin that buys ~1.5 SOL a minute and waits on one that buys ~20 a minute
        val small = Wave9735(6, 2.0, 0.5, 0.98, 0.5, lifeBuySol = 15.0, lifeSellSol = 6.0, lifeSpanMs = 600_000L, flowMs = 60_000L)
        val big = Wave9735(6, 2.0, 0.5, 0.98, 0.5, lifeBuySol = 200.0, lifeSellSol = 80.0, lifeSpanMs = 600_000L, flowMs = 60_000L)
        assertNull(ChartDirection9607.waveWait9735(small, lifeShare = 0.98))
        assertEquals(thin, ChartDirection9607.waveWait9735(big, lifeShare = 0.98))
    }

    @Test fun atItsHighBuyersWeakerThanItsOwnBalanceWait() {
        // UMBERFINCH-like: buying at its pace, but the wave's buyer share (0.58) under its own whole-tape share (0.70)
        val w = Wave9735(40, 10.0, 7.3, 0.97, 0.5, lifeBuySol = 70.0, lifeSellSol = 30.0, lifeSpanMs = 580_000L, flowMs = 60_000L)
        assertEquals(thin, ChartDirection9607.waveWait9735(w, lifeShare = 0.97))
    }

    @Test fun floatingPointEqualityDoesNotInventThinBuyers() {
        val w = Wave9735(6, 3.0 - 1e-14, 1.0, 1.0, 0.5,
            lifeBuySol = 3.0, lifeSellSol = 1.0, lifeSpanMs = 60_000L, flowMs = 60_000L)
        assertNull(ChartDirection9607.waveWait9735(w, lifeShare = 1.0))
        assertEquals(thin, ChartDirection9607.waveWait9735(w.copy(buySol = 2.99), lifeShare = 1.0))
    }

    @Test fun belowItsHighNothingChanges() {
        // 613w3AVZ: a dip 11 % under its high, 0.42 SOL bought against 0.91, three buys: bought and made +33.5 %
        val w = Wave9735(3, 0.42, 0.91, 0.89, 0.2, lifeBuySol = 40.0, lifeSellSol = 30.0, lifeSpanMs = 900_000L, flowMs = 60_000L)
        assertNull(ChartDirection9607.verdict9805(null, null, w, 0.89))
        val thinBelow = Wave9735(4, 0.29, 0.0, 0.8, 0.5, lifeBuySol = 85.3, lifeSellSol = 0.0, lifeSpanMs = 64_000L, flowMs = 60_000L)
        assertNull(ChartDirection9607.waveWait9735(thinBelow, lifeShare = 0.8))
    }

    @Test fun withNoTapeReadThisDecidesNothing() {
        assertNull(ChartDirection9607.waveWait9735(Wave9735(6, 2.0, 0.5, 0.98, 0.5), lifeShare = 0.98))
    }
}
