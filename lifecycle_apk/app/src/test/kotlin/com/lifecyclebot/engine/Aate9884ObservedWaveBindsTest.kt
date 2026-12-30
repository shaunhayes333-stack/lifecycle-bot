package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9884 — a wave read holds a LIVE buy only when the coin's own trades were seen. Replay behind each line: the phone's
 * saved 10-second tape of 20 December (1,184 decisions on 163 coins), in ChartDirection9607's 9884 note.
 */
class Aate9884ObservedWaveBindsTest {
    private val cd = ChartDirection9607
    private fun w(reason: String?, share: Double, observed: Boolean) = cd.executionWait9884(reason, share, observed)

    @Test fun anUnreadTapeHoldsNothingButTheLaunchProbation() {
        for (r in listOf(cd.NO_BUYERS_REASON_9735, cd.QUIET_REASON_9771, cd.HIGH_REASON_9607, cd.TOP_REASON_9735, cd.SELLERS_REASON_9735,
            cd.TURN_WAIT_9750, cd.THIN_AT_TOP_REASON_9852, cd.SAME_RUN_REASON_9744, cd.RED_REASON_9607))
            for (share in listOf(0.5, 0.99, Double.NaN)) assertNull("$r@$share", w(r, share, observed = false))   // 6oC6iD, 27 Dec
        assertEquals(cd.EARLY_REASON_9751, w(cd.EARLY_REASON_9751, Double.NaN, observed = false))
        // V5.0.9905 (R933): a fall read on its price with its trades unheard shows no reclaim and waits (20267, Genie, NEO)
        assertEquals(cd.RED_REASON_9607, cd.executionWait9884(cd.RED_REASON_9607, 0.88, false, reclaim = false))
        assertEquals(cd.RED_REASON_9607, cd.executionWait9884(cd.RED_REASON_9607, 0.88, false, reclaim = cd.reclaims9816(cd.noTape9891)))
        assertNull(w(null, 0.99, true))
    }

    @Test fun seenTradesBindTheFourLosingReads() {
        assertEquals("under three buys, any height (n202, -6.8 %)", cd.NO_BUYERS_REASON_9735, w(cd.NO_BUYERS_REASON_9735, 0.6, true))
        assertEquals(cd.QUIET_REASON_9771, w(cd.QUIET_REASON_9771, 0.6, true))
        assertEquals("the same run, late (n603, -9.0 %)", cd.SAME_RUN_REASON_9744, w(cd.SAME_RUN_REASON_9744, 0.7, true))
        for (r in listOf(cd.TOP_REASON_9735, cd.HIGH_REASON_9607, cd.TURN_WAIT_9750, cd.THIN_AT_TOP_REASON_9852))
            assertEquals("at its high: $r", r, w(r, 0.96, true))
        // V5.0.9891 (R930): R265 as the owner took it, sellers ahead is not a top wait; R276's stall and fresh turn bind at any height
        assertNull(w(cd.SELLERS_REASON_9735, 0.96, true))
        assertEquals(cd.TURN_WAIT_9750, w(cd.TURN_WAIT_9750, 0.7, true))
        assertEquals("R276: falling with nobody reclaiming (6tnF34)", cd.RED_REASON_9607, cd.executionWait9884(cd.RED_REASON_9607, 0.89, true, reclaim = false))
    }

    @Test fun aReadSilenceIsSeenAndAnUnheardMoveIsNot() {
        // V5.0.9891 (R930): 94gHQf (tape read, 0 trades in its wave, price flat) and C44Mhq (nothing ever heard, flat) were signed
        val quiet = ChartDirection9607.Wave9735(0, 0.0, 0.0, Double.NaN, Double.NaN)
        assertTrue(cd.observed9884(quiet))
        assertTrue(cd.observed9884(cd.noTape9891))
        assertEquals(cd.NO_BUYERS_REASON_9735, cd.verdict9805(null, null, quiet, 1.0))
        assertEquals(cd.NO_BUYERS_REASON_9735, cd.verdict9805(null, null, cd.noTape9891, 0.85))
        // 6oC6iD, HRgXGX (27 Dec): the price moved and the stream heard nothing: unread, its trades are asked for, nothing holds
        assertFalse(cd.observed9884(cd.noTape9891, unheardMove = true))
        assertFalse(cd.observed9884(quiet, unheardMove = true))
        assertNull(cd.verdict9805(null, null, cd.noTape9891, 0.85, observed = false))
        assertTrue("traded SOL is always seen", cd.observed9884(ChartDirection9607.Wave9735(1, 0.01, 0.0, Double.NaN, Double.NaN), unheardMove = true))
        assertFalse(cd.observed9884(null))
    }

    @Test fun aDipWithBuyersAndAFallAreBought() {
        assertNull("sellers ahead under the top with buyers arriving is a dip (613w3AVZ, +33.5 %)", w(cd.SELLERS_REASON_9735, 0.89, true))
        assertNull("no pullback read under the top", w(cd.TOP_REASON_9735, 0.90, true))
        assertNull("colour is never a wait (falling with buyers ahead: n142, +12.1 %)", cd.executionWait9884(cd.RED_REASON_9607, 0.8, true, reclaim = true))
        assertNull(w(cd.RED_REASON_9607, 0.99, true))
        assertNull("a height that was not read is not a top", w(cd.TOP_REASON_9735, Double.NaN, true))
    }

    @Test fun approvalAndSigningUseTheOneRule() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue(src.contains("val wait: String? get() = executionWait9884(reason, share, observed9884, reclaim)"))
        assertTrue(src.contains("return early ?: executionWait9884(wait, share, seen9884, reclaim9891).also { noteAtTop9805(it) }"))
        for (r in listOf(cd.EARLY_REASON_9751, cd.SAME_RUN_REASON_9744, cd.NO_BUYERS_REASON_9735, cd.QUIET_REASON_9771,
            cd.HIGH_REASON_9607, cd.TOP_REASON_9735, cd.TURN_WAIT_9750, cd.THIN_AT_TOP_REASON_9852))
            assertEquals("the admission keeps the bound value", r, cd.executionChartWait9882(w(r, .98, true)))
        assertEquals("R933: a held fall reaches the admission", cd.RED_REASON_9607, cd.executionChartWait9882(cd.RED_REASON_9607))
        assertNull(cd.executionChartWait9882("CHART_RED_60S_9607"))
        assertTrue(src.contains("wave == null || wave === failedTape -> false"))
        assertTrue(src.contains("observed9884(wave, unheardMove9760(read), read.state != State9607.UNREAD))"))
    }
}
