package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087 as Trace
import com.lifecyclebot.engine.truth.StopFill9441
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9745SellClockTest {
    @Before fun start() = Trace.resetForTest9087()
    @After fun finish() = Trace.resetForTest9087()

    private fun receipt(mint: String, trigger: Boolean, elapsed: Long): Trace.Leg9087 {
        val t = 1_800_000_000_000L
        if (trigger) Trace.sellTrigger9087(mint, "STOP", t)
        Trace.sellStart9087(mint, "T", "STOP", 1.0, t, t)
        Trace.onTx9087(mint, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t + 100L, mint)
        Trace.onTx9087(mint, "SELL", "CONFIRMED", "JUPITER", t + elapsed, mint)
        return Trace.readLeg9311(JSONObject(Trace.journalLeg9278(mint, "SELL", mint)!!.json()))
    }

    @Test fun aConfirmedCallDoesNotProveATriggerAfterRestart() {
        val l = receipt("fallback", false, 4600)
        val c = Trace.COLUMNS_9087.zip(Trace.columns9087(l, 1.0)).toMap()
        assertEquals("", c["Decision->Call (ms)"])
        assertEquals("", c["Decision->Confirmed (ms)"])
        assertEquals("100", c["Call->Send (ms)"])
        assertEquals("4500", c["Send->Confirmed (ms)"])
        assertEquals(0L, l.reportedDecisionMs9745)
        assertEquals(l.callMs, l.decidedMs)
        assertTrue(StopFill9441.columns9441(l, "missing", 1.0, 1.0).all { it.isEmpty() })
        val row = Trace.recentLines9087().single()
        assertTrue(row, row.contains("decided->call -") && row.contains("total -") && row.contains("origin=CALL_FALLBACK"))
        assertEquals("SELL{n=0}", Trace.budget9115(listOf(l), "SELL"))
    }

    @Test fun delayedOrCoalescedRefusalCannotEraseAnotherLaunch() {
        val first = Trace.sellTrigger9087("same", "STOP", 1000L)
        assertNotNull(first)
        Trace.withdrawTrigger9142("same")
        val next = Trace.sellTrigger9087("same", "STOP", 1000L)
        assertEquals(first, next)
        assertNotSame(first, next)
        Trace.withdrawLaunch9747("same", first)
        val coalesced = Trace.sellTrigger9087("same", "later", 1050L)
        assertNull(coalesced)
        Trace.withdrawLaunch9747("same", coalesced)
        assertNull(Trace.sellTrigger9087("same", "still pending", 1100L))
        Trace.withdrawLaunch9747("same", next)
        assertNotNull(Trace.sellTrigger9087("same", "new", 1200L))
    }

    @Test fun explicitZeroDelayAndLateExecutionsRemainInBothWindows() {
        val fast = receipt("fast", true, 5000)
        val late = receipt("late", true, 10000)
        val calls = listOf(fast, late, receipt("unproven", false, 3000))
        assertEquals(fast.callMs, fast.reportedDecisionMs9745)
        assertTrue(Trace.budget9115(calls, "SELL").contains("SELL{n=2 within5s=1"))
        val strict = Trace.strictFillLine9564(calls)
        assertTrue(strict, strict.contains("SELL{retained=3 exact=2 under10s=1 atOrOver10s=1 unknown=1}"))
    }
}
