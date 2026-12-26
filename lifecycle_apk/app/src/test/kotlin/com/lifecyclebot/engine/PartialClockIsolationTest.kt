package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087 as Trace
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test

class PartialClockIsolationTest {
    @Before fun setup() = Trace.resetForTest9087()
    @After fun cleanup() = Trace.resetForTest9087()

    private fun slice(sig: String, pid: String = "one", call: Long = 30L, sent: Long = 70L, done: Long = 90L) {
        Trace.confirmedPartial("M", pid, 10L, "S", "SLICE", call, 40L, sent, done, sig, "JUPITER")
    }

    private fun full() {
        Trace.sellStart9087("M", "S", "STOP", 1.0, 19L, 20L)
        Trace.onTx9087("M", "SELL", "SUBMIT_ATTEMPTED", "JUPITER", 60L, "full")
    }

    private fun finish() {
        Trace.onTx9087("M", "SELL", "CONFIRMED", "JUPITER", 100L, "full")
        val f = requireNotNull(Trace.journalLeg9278("M","SELL","full"))
        assertEquals("STOP", f.reason)
        assertEquals(85L, Trace.strictFillSpan9564(f))
        assertEquals(1, f.submits)
        assertEquals(60L, Trace.confirmedSendAt9465(f))
    }

    @Test fun partialNeverConsumesAnArmedStop() {
        Trace.sellTrigger9087("M","STOP",15L)
        slice("partial")
        full()
        finish()
    }

    @Test fun interleavedSignaturesAndRecoveredClocksStayIndependent() {
        Trace.sellTrigger9087("M","STOP",15L)
        full()
        slice("partial")
        val row = requireNotNull(Trace.journalLeg9278("M","PARTIAL_SELL","partial"))
        for (leg in listOf(row, Trace.readLeg9311(JSONObject(row.json())))) {
            assertTrue(leg.matchesJournal("one",10L))
            assertFalse(leg.matchesJournal("another",10L))
            assertFalse(leg.matchesJournal("one",11L))
            assertFalse(leg.matchesJournal("",0L))
            assertEquals(0L, leg.decidedMs)
            assertEquals(30L, leg.callMs)
            assertEquals(70L, Trace.confirmedSendAt9465(leg))
            assertEquals(90L, leg.confirmMs)
            assertNull(Trace.strictFillSpan9564(leg))
            assertEquals("EXACT_CONFIRMED_SIGNATURE", Trace.sendClockBasis9465(leg))
        }
        finish()
    }

    @Test fun absentIdentityAndBadClockOrderNeverSupplyProof() {
        slice("a", pid="")
        slice("b", call=41L)
        slice("c", sent=39L)
        slice("d", done=69L)
        slice("e", call=9L)
        slice("")
        for (sig in listOf("a","b","c","d","e","")) assertNull(Trace.journalLeg9278("M","PARTIAL_SELL",sig))
    }

    @Test fun slowChainTimeIsKeptEvenWithoutTheTrigger() {
        slice("slow",done=12_490L)
        val leg=requireNotNull(Trace.journalLeg9278("M","PARTIAL_SELL","slow"))
        assertEquals(12_420L, leg.confirmMs-Trace.confirmedSendAt9465(leg))
        assertNull(Trace.strictFillSpan9564(leg))
        assertNull(Trace.journalLeg9278("N","PARTIAL_SELL","slow"))
        assertNull(Trace.journalLeg9278("M","BUY","slow"))
    }
}
