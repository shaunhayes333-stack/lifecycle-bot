package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.ChartDirection9607 as Chart
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.ExecutionTicketMachine6411 as Tickets
import org.junit.Assert.*
import org.junit.Test

/** Boundary replay: actual candidate, admission, edge and FDG own-setup checks;
 * then the actual ticket state machine, without a provider or real money.
 * This does not simulate an on-chain fill. */
class Aate9882QualifiedBuyPathTest {
    private fun candidate(mint: String, chart: String? = null) = Admission.Candidate8136(
        mint = mint, lane = "MOONSHOT", selectedSetup = "BASE_ACCUM", stage = "BASE",
        priceAgeMs = 1_000L, expectedGrossPct = 25.0, costPct = 4.0,
        costSizeSol = .05, nativeQualified8213 = true, nativeSetup8213 = "BASE_ACCUM",
        live = true, liveEdge8114 = "CARRIED_8538", chartWait9607 = chart,
        firedSetups8528 = setOf("BASE_ACCUM"),
        setups = listOf(Admission.Evidence8136(kind = "SETUP", id = "BASE_ACCUM",
            n = 30, meanPct = 28.0, sePct = 3.0, runnerRate = .25))
    )

    @Test fun qualifyingTokensWithEachFormerChartVetoReachTicketBoundary() {
        val observations = listOf(null, Chart.RED_REASON_9607, Chart.HIGH_REASON_9607,
            Chart.NO_BUYERS_REASON_9735, Chart.TURN_WAIT_9750, Chart.QUIET_REASON_9771,
            Chart.TOP_REASON_9735, Chart.THIN_AT_TOP_REASON_9852)
        Tickets.resetForTest()
        try {
            for ((i, observation) in observations.withIndex()) {
                val mint = "qualified9882-$i"
                // V5.0.9884 — these coins' trades were not read: no wave reading holds an unread tape
                val c = candidate(mint, Chart.executionWait9884(observation, 0.99, false))
                val admission = Admission.decide8136(c)
                assertEquals("$observation ${admission.trace}", Admission.Terminal8136.ADMIT, admission.terminal)
                assertNull(observation, LiveEdgeGate7877.liveNo9746(admission))
                assertTrue(observation, fdgOwnSetupClears(admission))
                // V5.0.10002 (R414): unread, the send waits while the coin's trades are fetched, then the boundary clears
                val now = System.currentTimeMillis()
                assertEquals("read first", Chart.UNREAD_REASON_10001, Chart.demandBeforeSigning(TokenState(mint = mint), now))
                assertNull("actual signing chart boundary", Chart.demandBeforeSigning(TokenState(mint = mint), now + Chart.READ_GRACE_MS_10001))
                // Exercise the production ticket constructor and authorization transition.
                // No network, no injected signature, and no synthetic confirmed trade.
                val ticket = Tickets.create("test-wallet", mint, "TEST", c.lane, "BUY", "9882-$i", true)
                assertEquals(mint, ticket.mint)
                assertEquals(c.lane, ticket.lane)
                assertTrue(Tickets.transition(ticket, Tickets.State.CREATED, Tickets.State.AUTHORISED))
            }
        } finally { Tickets.resetForTest() }
    }

    @Test fun formerChartVetoCannotOverrideActualRefusals() {
        val c = candidate("adverse9882", Chart.NO_BUYERS_REASON_9735)
        val cases = listOf(c.copy(safetyRefusal = "HONEYPOT"), c.copy(pastPeak9603 = "0.44@225m"),
            c.copy(freshTopFading9606 = "FRESH_TOP_FADING_9606"),
            c.copy(chartWait9607 = Chart.EARLY_REASON_9751), c.copy(priceAgeMs = Long.MAX_VALUE),
            c.copy(costPct = 100.0), c.copy(missingInputs = listOf("liquidity")))
        for (adverse in cases) {
            val d = Admission.decide8136(adverse)
            assertFalse("adverse token must not reach the ticket boundary: ${d.trace}", fdgOwnSetupClears(d))
        }
    }
}
