package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9819 (R278) — pump.fun's 5-minute buy-and-burn after graduation is not buyers arriving. */
class Aate9819BoostIsNotBuyersTest {
    @Test fun theBoostWindowIsFiveMinutesFromGraduationAndSkipsMayhem() {
        val g = 1_000_000L
        assertTrue(ChartDirection9607.inBoost9819(g, false, g))
        assertTrue(ChartDirection9607.inBoost9819(g, false, g + 299_999L))
        assertFalse(ChartDirection9607.inBoost9819(g, false, g + 300_000L))
        assertFalse("mayhem coins get no boost", ChartDirection9607.inBoost9819(g, true, g + 60_000L))
        assertFalse("never seen graduated", ChartDirection9607.inBoost9819(null, false, g))
        assertEquals(300_000L, ChartDirection9607.BOOST_MS_9819)
    }

    @Test fun theBoostWaveCarriesNoBuyersAndKeepsItsSellers() {
        val w = ChartDirection9607.Wave9735(12, 17.6, 2.0, 0.98, 0.05)
        val m = "BoostTest9819pump"
        assertEquals("not graduated: unchanged", w, ChartDirection9607.boostless9819(w, m, 5_000L))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        // V5.0.9827 (R284): the boost is read inside ownBuyers9826, at admission and at signing. was: "boostless9819((try { TradeTape8100.onTape9737(mint)"
        assertTrue(s.contains("val own = boostless9819(walletCapped9826(w, v?.distinctBuyers60s, v?.atMs, nowMs), mint, nowMs)"))
        assertTrue(s.contains("return if (boostNow9857(chain, grad, mayhem, nowMs)) w.copy(buys = 0, buySol = 0.0) else w"))   // V5.0.9861 (R402)
    }
}
