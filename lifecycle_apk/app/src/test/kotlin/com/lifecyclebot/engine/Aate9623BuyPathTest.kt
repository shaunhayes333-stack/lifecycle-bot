package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionEdge8180
import com.lifecyclebot.engine.truth.BuyPath9623
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9623 (R187) — owner, 18 Dec 18:45: "it needs a trading pathway clean up. tools much stacked on tokens to get to a
 * buy"; "All four in one build"; pinned vetoes may change "Yes, with a replay". An admitted LIVE ticket is not re-decided
 * at the send. 18:29 report: LIVE_ENTRY_OBSERVED_ONLY 131, MOONSHOT 39 tickets / 1 sent / 35 MOONSHOT_MINT_WATCH_ONLY;
 * 2FW6N6 QUALITY refused EDGE_CONSUMED at move 0.00 % (expected 8.28 %, cost 14.80 %).
 */
class Aate9623BuyPathTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()
    private fun proof(mode: String) = AdmissionEdge8180.Proof8198(mode, "mint", "MOONSHOT", 1L, "b", null, 0L)

    @Test fun theSendJudgesTheMoveNotTheTrip() {
        assertNull("2FW6N6: no move, cost above the expected move", BuyPath9623.sendMove9623(0.0, Double.NaN, 8.28))
        assertNull(BuyPath9623.sendMove9623(-4.0, 20.0, 8.0))
        assertNull(BuyPath9623.sendMove9623(5.0, 20.0, 8.0))
        assertEquals("EXHAUSTED_RALLY", BuyPath9623.sendMove9623(3.0, Double.NaN, 8.0))
        assertEquals("OVER_CAP", BuyPath9623.sendMove9623(12.0, 10.0, 50.0))
        assertEquals("EDGE_CONSUMED", BuyPath9623.sendMove9623(9.0, 20.0, 8.0))
        assertEquals("ECONOMICS_UNAVAILABLE", BuyPath9623.sendMove9623(Double.NaN, 20.0, 8.0))
    }

    @Test fun onlyALiveAdmissionProofCounts() {
        assertFalse(BuyPath9623.admittedLive9623(null))
        assertTrue(BuyPath9623.admittedLive9623(proof("LIVE")))
        assertFalse(BuyPath9623.admittedLive9623(proof("PAPER")))
    }

    @Test fun anAdmittedTicketIsNotObservedOnly() {
        val ex = src("Executor.kt")
        val at = ex.indexOf("if (liveEntryDecision.mintWatchOnly) {")
        val adv = ex.indexOf("val stylePivotAdvisory", at)
        val block = ex.substring(at, adv)
        assertTrue(ex.indexOf("BuyPath9623.admittedLive9623(sealedIntent7835?.admissionProof)") in 0 until at)
        // un-admitted: observed only, as before; admitted: counted and carried as the advisory shape
        assertTrue(block.indexOf("if (!admitted9623) {") < block.indexOf("return observeOnlyLiveEntry("))
        assertTrue(block.contains("noteAdmittedWatch9623()"))
        assertTrue(ex.substring(0, at).contains("BuyPath9623.noteWatchOnlyPassed9623(ts.mint, ts.symbol,"))
        assertTrue(ex.contains("val stylePivotAdvisory = liveEntryDecision.decision == \"DEFER\" || (liveEntryDecision.mintWatchOnly && admitted9623)"))
        // the pre-lease checks after it are unchanged: unresolved lane, sniper launch identity, the lease
        assertTrue(ex.indexOf("return observeOnlyLiveEntry(\"OBSERVE_ONLY_CANON_LANE_UNRESOLVED\"") > adv)
    }

    @Test fun anAdmittedSendKeepsThePriceGuards() {
        val e = src("truth/EntryEconomics8329.kt").substringAfter("fun preBroadcastRefusal8329(").substringBefore("synchronized(book)")
        assertTrue("the 2 % band runs first", e.indexOf("DecisionWindow9145.check9145(") < e.indexOf("admitted9623 -> BuyPath9623.sendMove9623("))
        assertTrue("the desk branch stays ahead", e.indexOf("desk9619 -> deskChase9619(move, quoteCap9563)") < e.indexOf("admitted9623 ->"))
        assertTrue(e.contains("BuyPath9623.noteCostRecorded9623("))
        assertTrue(e.contains("if (!desk9619 && !admitted9623 && (!expected.isFinite() || !cost.isFinite()))"))
        assertTrue(src("TradePath9074.kt").contains("BuyPath9623.line9623()"))
    }
}
