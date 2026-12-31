package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Buyers
import com.lifecyclebot.engine.truth.ChartDirection9607 as Chart
import com.lifecyclebot.engine.truth.ChartTurn9727 as Turn
import org.junit.Assert.*
import org.junit.Test

class AateMemeRecheckTest {
    // V5.0.9952 (R954, owner 31 Dec: "9793 and 9771 ... the good behaviour and trading found"): the fresh turn is read and
    //    recorded as on 5.0.9793, and holds no buy (3fX1NG, +177.9 % on 5.0.9951, waited FRESH_TURN x18).
    @Test fun aFreshReversalIsReadButNoLongerHoldsABuy9952() {
        val w = Chart.Wave9735(4, 0.42, 0.91, 0.89, 0.11, freshSelling = true)
        for (sold in listOf(0.20, 0.42, 0.91)) {
            assertEquals(Chart.TURN_WAIT_9750, Chart.liveDemandWait(w.copy(sellSol = sold)))
            assertNull(Chart.verdict9805(null, null, w.copy(sellSol = sold), 0.89))
        }
        assertNull(Chart.verdict9805(null, null, w.copy(freshSelling = false), 0.89))
        assertEquals(Chart.NO_BUYERS_REASON_9735, Chart.liveDemandWait(w.copy(buys = 1)))
        assertNull(Chart.verdict9805(null, null, Chart.Wave9735(44, 36.83, 21.17, 1.0, 0.15), 1.0))
    }

    @Test fun aRetryNeedsASignedBuyAfterRefusalKnownAtReadTime() {
        Buyers.clearForTest()
        try {
            val t = 100000L
            val m = "recheckpump"
            repeat(3) { Buyers.note(m, "ABC"[it].toString().repeat(43), 1.0, true, t-2000+it*1000, "s$it") }
            Buyers.note("other", "D".repeat(43), 1.0, true, t+500, "other")
            Buyers.note(m, "D".repeat(43), 1.0, false, t+700, "sale")
            Buyers.note(m, "E".repeat(43), 1.0, true, t+800, "late", t+900, t+1000)
            assertFalse(Buyers.followThroughAfter(m,t,t+999))
            assertTrue(Buyers.followThroughAfter(m,t,t+1000))
            assertFalse(Buyers.followThroughAfter(m,t,t+30000))
        } finally { Buyers.clearForTest() }
    }

    @Test fun anOpeningBurstCannotCertifyALaterUnsignedMove() {
        Buyers.clearForTest()
        try {
            val m = "launchpump"
            val birth = 100000L
            val after = birth + Chart.OPENER_MS_9751 - 1L
            repeat(3) { Buyers.note(m, "ABC"[it].toString().repeat(43), 1.0, true, birth+it*1000, "s$it") }
            assertEquals(3, Buyers.signedBreadth9879(m, birth+3000))
            Buyers.note(m, "D".repeat(43), 1.0, true, birth+3000, "")
            assertNull(Buyers.signedBreadth9879(m, birth+3000, after))
            Buyers.note(m, "E".repeat(43), 1.0, true, birth+3001, "real")
            assertEquals(3, Buyers.signedBreadth9879(m, birth+3001, after))
        } finally { Buyers.clearForTest() }
    }

    @Test fun safetyAndStructuralRefusalsDoNotCreateAWake() {
        Turn.resetForTest()
        try {
            fun fate(m: String) = Turn.observedFate(m,"PROBATION_WATCHED_9764",102000L,true)
            for (r in listOf("SAFETY_REFUSED_8136","STRUCTURAL_RISK_8136","EXPIRED_TASK")) {
                Turn.requestRecheck("a",r,100000L)
                assertEquals("PROBATION_NO_WAIT",fate("a"))
            }
            Turn.requestRecheck("b","EXPIRED_MEME_RECEIVER",100000L)
            assertEquals("PROBATION_NO_DISPATCHER",fate("b"))
            Turn.admitted("b")
            assertEquals("PROBATION_UNARMED",fate("b"))
        } finally { Turn.resetForTest() }
    }
}
