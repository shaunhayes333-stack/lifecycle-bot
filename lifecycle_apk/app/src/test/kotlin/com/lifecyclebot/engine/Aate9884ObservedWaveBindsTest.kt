package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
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
        assertNull(w(null, 0.99, true))
    }

    @Test fun seenTradesBindTheFourLosingReads() {
        assertEquals("under three buys, any height (n202, -6.8 %)", cd.NO_BUYERS_REASON_9735, w(cd.NO_BUYERS_REASON_9735, 0.6, true))
        assertEquals(cd.QUIET_REASON_9771, w(cd.QUIET_REASON_9771, 0.6, true))
        assertEquals("the same run, late (n603, -9.0 %)", cd.SAME_RUN_REASON_9744, w(cd.SAME_RUN_REASON_9744, 0.7, true))
        for (r in listOf(cd.TOP_REASON_9735, cd.SELLERS_REASON_9735, cd.HIGH_REASON_9607, cd.TURN_WAIT_9750, cd.THIN_AT_TOP_REASON_9852))
            assertEquals("at its high: $r", r, w(r, 0.96, true))
    }

    @Test fun aDipWithBuyersAndAFallAreBought() {
        assertNull("sellers ahead under the top with buyers arriving is a dip (613w3AVZ, +33.5 %)", w(cd.SELLERS_REASON_9735, 0.89, true))
        assertNull("no pullback read under the top", w(cd.TOP_REASON_9735, 0.90, true))
        assertNull("colour is never a wait (falling with buyers ahead: n142, +12.1 %)", w(cd.RED_REASON_9607, 0.8, true))
        assertNull(w(cd.RED_REASON_9607, 0.99, true))
        assertNull("a height that was not read is not a top", w(cd.TOP_REASON_9735, Double.NaN, true))
    }

    @Test fun approvalAndSigningUseTheOneRule() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue(src.contains("val wait: String? get() = executionWait9884(reason, share, observed9884)"))
        assertTrue(src.contains("return early ?: executionWait9884(wait, share, seen9884).also { noteAtTop9805(it) }"))
        for (r in listOf(cd.EARLY_REASON_9751, cd.SAME_RUN_REASON_9744, cd.NO_BUYERS_REASON_9735, cd.QUIET_REASON_9771,
            cd.HIGH_REASON_9607, cd.TOP_REASON_9735, cd.SELLERS_REASON_9735, cd.TURN_WAIT_9750, cd.THIN_AT_TOP_REASON_9852))
            assertEquals("the admission keeps the bound value", r, cd.executionChartWait9882(w(r, .98, true)))
        assertNull(cd.executionChartWait9882(cd.RED_REASON_9607))
        assertNull(cd.executionChartWait9882("CHART_RED_60S_9607"))
        assertTrue(src.contains("wave != null && wave !== absentTape && wave !== failedTape && wave.observedSol9878"))
    }
}
