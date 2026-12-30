package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartDirection9607.Wave9735
import com.lifecyclebot.engine.truth.ChartTurn9727
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9901 (R931) — a chart wait at the coin's own top wakes when the coin's own wave clears it. ELONGATE (GJhEFG, +1528 %) and
 * FpC2Ng (+457 %) were re-looked once on 5.0.9891, refused THIN_BUYERS_AT_TOP_9852, and never judged again while they ran:
 * a top wait only woke on a turn to GREEN, and a coin already green at its top never turns.
 */
class Aate9901TopWaitWakesTest {
    private val cd = ChartDirection9607

    @Test fun speedStillWaitsWhileItsWaveIsThinAtItsTop() {
        // SPEED (5ikSNV8p, R311): the creator's 85 SOL set its pace; the wave bought 0.29 SOL at its own high
        val thin = Wave9735(4, 0.29, 0.0, 1.0, 0.5, lifeBuySol = 85.30, lifeSellSol = 0.0, lifeSpanMs = 64_000L, flowMs = 60_000L)
        assertEquals(cd.THIN_AT_TOP_REASON_9852, cd.waveWait9735(thin, 1.0))
        assertFalse(ChartTurn9727.topClear9901(thin, 1.0))
    }

    @Test fun aRunnerWhoseBuyingReachesItsOwnPaceClearsItsTopWait() {
        // the same coin once its wave buys at its own pace and balance, with a pullback taken: the top wait has cleared
        val running = Wave9735(30, 90.0, 5.0, 0.98, 0.12, lifeBuySol = 85.30, lifeSellSol = 10.0, lifeSpanMs = 64_000L, flowMs = 60_000L)
        assertEquals(null, cd.waveWait9735(running, 0.98))
        assertTrue(ChartTurn9727.topClear9901(running, 0.98))
        // sellers ahead or under three buyers never clears it
        assertFalse(ChartTurn9727.topClear9901(running.copy(buySol = 4.0, sellSol = 5.0), 0.98))
        assertFalse(ChartTurn9727.topClear9901(running.copy(buys = 2), 0.98))
    }

    @Test fun theTopWaitsAreWokenByTheirOwnClearNotOnlyByAGreenTurn() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartTurn9727.kt").readText()
        assertTrue(src.contains("recovered || greenNow(mint, nowMs) || (w.needsTopClear && topCleared9901(mint, nowMs))"))
        for (r in listOf("THIN_AT_TOP_REASON_9852", "TOP_REASON_9735", "HIGH_REASON_9607")) assertTrue(r, src.contains("ChartDirection9607.$r"))
    }

    @Test fun nothingHeardAndNothingPricedIsNotASilence() {
        // Aate9762: a coin with no trade ever heard and no price read is unread (R237), not a seen silence
        assertFalse(cd.observed9884(cd.noTape9891, unheardMove = false, priceSeen = false))
        assertTrue("C44Mhq: no trade heard, its price read flat", cd.observed9884(cd.noTape9891, unheardMove = false, priceSeen = true))
        assertTrue("a read tape answers whatever the price read", cd.observed9884(Wave9735(0, 0.0, 0.0, Double.NaN, Double.NaN), priceSeen = false))
    }
}
