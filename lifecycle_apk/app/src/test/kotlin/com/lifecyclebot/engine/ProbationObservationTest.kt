package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartTurn9727 as chart
import com.lifecyclebot.engine.truth.PromoteFate9346
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ProbationObservationTest {
    private val t = 1_798_000_000_000L
    private val m = "r".repeat(40)
    private val member = PromoteFate9346.fateOf9346(null, 1e-7, 5_000.0, 9_000.0, inProbation9764 = true)
    private fun observed(at: Long, live: Boolean = true) = chart.observedFate(m, member, at, live)

    @Before fun start() = chart.resetForTest()
    @After fun end() = chart.resetForTest()

    @Test fun membershipDoesNotProveAListener() {
        chart.watchProbation9764(m, t, live = false)
        assertEquals("PROBATION_PAPER", observed(t, false))
        assertEquals("PROBATION_NO_WAIT", observed(t))
        chart.refused(m, "MANDATE_MOVE_SPENT_9526", t)
        assertEquals("PROBATION_NO_DISPATCHER", observed(t))
        chart.dispatchGreen = { _, _ -> fail("observation dispatched work") }
        val before = chart.line()
        assertEquals("PROBATION_PAPER", observed(t, false))
        assertEquals("PROBATION_CLOCK_UNKNOWN", observed(t - 1))
        assertEquals(member, observed(t + chart.WINDOW_MS))
        assertEquals("PROBATION_EXPIRED", observed(t + chart.WINDOW_MS + 1))
        assertEquals(before, chart.line())
        chart.admitted(m)
        assertEquals("PROBATION_UNARMED", observed(t))
        chart.watchProbation9764(m, t + 1, live = true)
        assertEquals(member, observed(t + 1))
    }

    @Test fun pendingRetriedSpentAndCappedAreNotInterchangeable() {
        val handoffs = mutableListOf<chart.Wake>()
        chart.dispatchGreen = { _, w -> handoffs.add(w) }
        chart.refused(m, "MANDATE_MOVE_SPENT_9526", t)
        assertTrue(chart.onTrade(m, t + 1000) { _, _ -> true })
        assertEquals("PROBATION_PENDING", observed(t + 1000))
        handoffs.last().retry()
        assertEquals(member, observed(t + 1000))
        repeat(chart.MAX_WAKES) { index ->
            val at = t + 2000L * (index + 1)
            if (index > 0) chart.refused(m, "MANDATE_MOVE_SPENT_9526", at - 1000)
            assertTrue(chart.onTrade(m, at) { _, _ -> true })
            handoffs.last().taken()
            assertEquals(if (index + 1 == chart.MAX_WAKES) "PROBATION_CAPPED" else "PROBATION_UNARMED", observed(at))
            if (index + 1 == chart.MAX_WAKES) {
                chart.admitted(m)
                chart.watchProbation9764(m, at + 1, live = true)
                assertEquals("PROBATION_CAPPED", observed(at + 1))
                assertFalse(chart.onTrade(m, at + 2000L) { _, _ -> true })
            }
        }
        assertEquals(chart.MAX_WAKES + 1, handoffs.size)
    }

    @Test fun protectionsAndHigherPriorityReasonsSurvive() {
        for (reason in listOf("NO_PRICE", "HARD_REJECT:LP", "HARD_REJECT:HOLDER", "BANNED_MAYHEM", "DUST_OR_UNREAD")) {
            for (live in listOf(false,true)) assertEquals(reason, chart.observedFate(m, reason, t, live))
        }
    }
}
