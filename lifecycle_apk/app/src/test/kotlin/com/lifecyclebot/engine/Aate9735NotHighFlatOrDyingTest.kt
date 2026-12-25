package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9735 — a LIVE buy needs buyers now, and is not taken at the top. The shapes are the owner's own buys of 25 and 26 December. */
class Aate9735NotHighFlatOrDyingTest {
    private val cd = ChartDirection9607
    private val now = 1_798_207_298_000L
    private fun p(agoS: Long, px: Double, sol: Double, buy: Boolean) = Print8128(now - agoS * 1_000L, px, sol, buy)
    private fun wait(prints: List<Print8128>, life: Double = Double.NaN, flowMs: Long = cd.LAUNCH_FLOW_MS_9735) =
        cd.waveWait9735(cd.waveOf9735(prints, now, flowMs), life)

    @Test fun aCoinNobodyIsBuyingIsNotBought() {
        assertEquals("E29Nt8: no trade on the tape", cd.NO_BUYERS_REASON_9735, wait(emptyList()))
        // HJEDWN: 0 buys and 3 sells in the last minute, its buyers minutes ago.
        assertEquals(cd.NO_BUYERS_REASON_9735, wait(listOf(p(200, 1.07, 1.2, true), p(190, 1.05, 1.0, true), p(180, 1.04, 1.5, true),
            p(40, 0.99, 0.4, false), p(30, 0.985, 0.4, false), p(19, 0.98, 0.4, false))))
        assertEquals("two buys are not a crowd", cd.NO_BUYERS_REASON_9735, wait(listOf(p(90, 1.3, 1.0, true), p(20, 1.0, 1.0, true), p(5, 1.1, 1.0, true))))
        val quote = Print8128(now - 1_000L, 1.0, 0.0, true, priceOnly = true)
        assertEquals("a price reading is not a buyer", cd.NO_BUYERS_REASON_9735, wait(listOf(quote, quote, quote, quote)))
    }

    @Test fun aCoinBeingSoldIsNotBought() {
        // 9frRyB: 22.6 SOL bought against 23.8 sold in the minute before the buy; -25 %.
        assertEquals(cd.SELLERS_REASON_9735, wait(listOf(p(95, 4.3, 1.0, true), p(50, 3.4, 8.0, true), p(40, 3.5, 7.6, true), p(30, 3.6, 7.0, true),
            p(20, 3.65, 23.8, false))))
    }

    @Test fun aCoinAtItsTopWaitsForItsPullback() {
        // 71yxWD: x1.28 with no dip, six buys and no sell; -28 %.
        val top = listOf(p(50, 1.00, 0.5, true), p(40, 1.08, 0.6, true), p(30, 1.15, 0.6, true), p(20, 1.22, 0.8, true), p(9, 1.28, 0.9, true))
        assertEquals(cd.TOP_REASON_9735, wait(top))
        // The same coin after a 15 % pullback that turned up again, buyers ahead.
        val turned = top + listOf(p(7, 1.08, 0.3, false), p(5, 1.12, 0.6, true), p(3, 1.17, 0.7, true), p(1, 1.20, 0.8, true))
        assertNull(wait(turned))
        assertNull("a coin well under its whole-life high is not at its top", wait(top, life = 0.70))
    }

    @Test fun anOlderCoinIsReadOverTenMinutes() {
        val slow = listOf(p(900, 1.3, 1.0, true), p(500, 1.0, 0.8, true), p(300, 1.03, 0.8, true), p(120, 1.06, 0.9, true), p(80, 1.05, 0.2, false))
        assertEquals(cd.NO_BUYERS_REASON_9735, wait(slow))
        assertNull(wait(slow, flowMs = cd.OLDER_FLOW_MS_9735))
    }

    @Test fun noDoorWalksPastIt() {
        for (r in listOf(cd.NO_BUYERS_REASON_9735, cd.SELLERS_REASON_9735, cd.TOP_REASON_9735)) {
            val full = "CANDIDATE_ADMISSION_8136_$r"
            assertFalse("a launch fire does not pass $r", LaneAuthority8577.fireAdvisory9025(full))
            assertFalse("a pick does not pass $r", LaneAuthority8577.pickAdvisory9022(full))
            assertTrue("binding $r", LaneAuthority8577.binding8577(full))
        }
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue(src.contains("val unheld = wait9607(read, share, pastFirstHour = old) ?: waveWait"))
        assertTrue(src.contains("?: waveWait?.takeIf { it == SELLERS_REASON_9735 || clearedAgo !in 0L..CLEAR_HOLD_MS_9609 }"))
    }
}
