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

    // V5.0.9952 (R954, owner 31 Dec: "9793 and 9771 ... the good behaviour and trading found"): of the waves a seen tape reads,
    //    only nobody buying (94gHQf, C44Mhq) and thin buying at the coin's own high (SPEED, UMBERFINCH) hold a buy. The top, the
    //    stall, the fresh turn, the same run and one or two buys are records, as on 5.0.9793 (3fX1NG, FZaB3k, 6Hk8DB on 5.0.9951).
    @Test fun seenTradesBindOnlyNobodyBuyingAndThinAtItsHigh9952() {
        assertEquals("nobody bought, any height", cd.NO_BUYERS_REASON_9735, cd.executionWait9884(cd.NO_BUYERS_REASON_9735, 0.6, true, bought = false))
        assertEquals(cd.QUIET_REASON_9771, cd.executionWait9884(cd.QUIET_REASON_9771, 0.6, true, bought = false))
        assertNull("one buyer passes (CM8HcX49)", cd.executionWait9884(cd.NO_BUYERS_REASON_9735, 1.0, true, bought = true))
        assertEquals(cd.THIN_AT_TOP_REASON_9852, w(cd.THIN_AT_TOP_REASON_9852, 0.98, true))
        for (r in listOf(cd.TOP_REASON_9735, cd.HIGH_REASON_9607, cd.TURN_WAIT_9750, cd.SAME_RUN_REASON_9744, cd.SELLERS_REASON_9735))
            assertNull("a record: $r", w(r, 0.98, true))
        assertEquals("R933: falling with nobody reclaiming (6tnF34)", cd.RED_REASON_9607, cd.executionWait9884(cd.RED_REASON_9607, 0.89, true, reclaim = false))
        assertTrue(cd.waveBought9952(ChartDirection9607.Wave9735(1, 0.98, 0.84, Double.NaN, Double.NaN)))
        // V5.0.9971: one dust buy is no buyer (Cq9yT3 1 buy 0.01 SOL -7.4 %, 2H3oWM 0.01 SOL, CLuLCw 0.00 SOL)
        assertFalse(cd.waveBought9952(ChartDirection9607.Wave9735(1, 0.01, 0.0, Double.NaN, Double.NaN)))
        assertFalse(cd.waveBought9952(ChartDirection9607.Wave9735(1, 0.0, 0.0, Double.NaN, Double.NaN)))
        assertTrue(cd.waveBought9952(ChartDirection9607.Wave9735(3, 0.42, 0.91, Double.NaN, Double.NaN)))
        assertFalse(cd.waveBought9952(ChartDirection9607.Wave9735(0, 0.0, 0.0, Double.NaN, Double.NaN)))
        assertFalse(cd.waveBought9952(cd.noTape9891))
        assertFalse(cd.waveBought9952(null))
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
        assertTrue(src.contains("val wait: String? get() = coreWait10008 ?: executionWait9884(reason, share, observed9884, reclaim, bought9952, unreadHold10001)"))
        assertTrue(src.contains("return early ?: executionWait9884(wait, share, seen9884, reclaim9891, bought9952, hold10001).also { noteAtTop9805(it) }"))
        for (r in listOf(cd.EARLY_REASON_9751, cd.NO_BUYERS_REASON_9735, cd.QUIET_REASON_9771, cd.THIN_AT_TOP_REASON_9852))
            assertEquals("the admission keeps the bound value", r, cd.executionChartWait9882(cd.executionWait9884(r, .98, true, bought = false)))
        for (r in listOf(cd.SAME_RUN_REASON_9744, cd.HIGH_REASON_9607, cd.TOP_REASON_9735, cd.TURN_WAIT_9750))
            assertNull("a record never reaches the admission: $r", cd.executionChartWait9882(r))
        assertEquals("R933: a held fall reaches the admission", cd.RED_REASON_9607, cd.executionChartWait9882(cd.RED_REASON_9607))
        assertNull(cd.executionChartWait9882("CHART_RED_60S_9607"))
        assertTrue(src.contains("wave == null || wave === failedTape -> false"))
        assertTrue(src.contains("val observed10001 = observed9884(wave, unheardMove9760(read), read.state != State9607.UNREAD)"))   // V5.0.9952 (R954); V5.0.10002 names it
        assertTrue(src.contains("reason, share, reclaims9816(wave), observed10001, waveBought9952(wave), hold10001, youngWait10012 ?: thinWait10015)"))
    }
}
