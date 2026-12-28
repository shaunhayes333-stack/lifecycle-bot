package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartDirection9607.Wave9735
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** V5.0.9852 (R311) — SPEED and UMBERFINCH, bought at their own highs on thin buying; at the high a buy needs real SOL bought. */
class Aate9852ThinAtTopTest {
    private val thin = ChartDirection9607.THIN_AT_TOP_REASON_9852

    @Test fun speedAtItsHighWithFourTinyBuysWaits() {
        // +64 s, x26.5, at its own high: the wave held a few buys of 0.29 SOL in all and nothing sold (the 85 SOL was the creator's, outside the minute)
        val w = Wave9735(4, 0.29, 0.0, 1.0, 0.5)
        assertEquals(thin, ChartDirection9607.waveWait9735(w, lifeShare = 1.0))
        assertEquals(thin, ChartDirection9607.verdict9805(null, null, w, 1.0))
    }

    @Test fun umberfinchNearItsHighWithBuyersOnlySlightlyAheadWaits() {
        // 9 min 40 s, within its high, 51.4 SOL bought against 37.6 sold (1.37 to 1)
        val w = Wave9735(123, 51.4, 37.6, 0.97, 0.5)
        assertEquals(thin, ChartDirection9607.waveWait9735(w, lifeShare = 0.97))
        assertEquals(thin, ChartDirection9607.verdict9805(null, null, w, 0.97))
    }

    @Test fun atItsHighWithRealBuyingTheBuyPasses() {
        val w = Wave9735(20, 6.0, 2.0, 0.97, 0.5)
        assertNull(ChartDirection9607.waveWait9735(w, lifeShare = 0.97))
        assertNull(ChartDirection9607.verdict9805(null, null, w, 0.97))
    }

    @Test fun belowItsHighThinBuyingIsNotThisWait() {
        // 613w3AVZ: a dip 11 % under its high, 0.42 SOL bought against 0.91, three buys: bought and made +33.5 %
        val w = Wave9735(3, 0.42, 0.91, 0.89, 0.2)
        assertNull(ChartDirection9607.verdict9805(null, null, w, 0.89))
        val stillThinBelow = Wave9735(4, 0.29, 0.0, 0.8, 0.5)
        assertNull(ChartDirection9607.waveWait9735(stillThinBelow, lifeShare = 0.8))
    }
}
