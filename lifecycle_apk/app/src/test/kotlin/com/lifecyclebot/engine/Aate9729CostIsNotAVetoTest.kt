package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9729 (S11) — a coin that passed its own admission net of cost is not refused again because its target is under twice an estimate. */
class Aate9729CostIsNotAVetoTest {
    private fun inputs(proven: Boolean, target: Double, cost: Double, liquidityUsd: Double = 80_000.0) = LiveRiskPolicy7807.Inputs(
        lane = "SHITCOIN", equitySol = 1.0, upstreamSol = 0.05, execMinSol = 0.01, planStopPct = 15.0, planFirstTargetPct = target,
        planTargetPct = target, liquidityUsd = liquidityUsd, solUsd = 130.0, costAtSizePct8153 = { cost }, tradeableSol8153 = 0.9,
        laneDeployedSol8153 = 0.0, admissionProven8319 = proven, laneOpenLive = 0,
        liveCloses = 0, liveMeanNetPct = 0.0, liveTotalNetSol = 0.0, liveWrPct = 0.0, drawdownFrac = 0.0, laneDailyLossSol = 0.0,
        governorLossMult = 1.0, partialProviderEvidence = false, oracleUnproven = false,
    )

    @Test fun `an admitted coin survives a high cost estimate at half the size`() {
        val high = LiveRiskPolicy7807.decide(inputs(true, 40.0, 25.0))
        assertTrue(high.reason, high.open)
        assertTrue(high.labels.contains("COST_HIGH_SIZE_HALVED_9729"))
        assertTrue(high.sizeSol <= LiveRiskPolicy7807.decide(inputs(true, 40.0, 5.0)).sizeSol)
        assertEquals("the cost booked is the cost estimated", 25.0, high.costPct, 1e-9)
    }

    @Test fun `a target that does not cover its cost is refused, and so is a coin without an admission proof`() {
        assertEquals("COST_CONSUMES_MOVE_7807", LiveRiskPolicy7807.decide(inputs(true, 20.0, 25.0)).reason)
        assertEquals("COST_CONSUMES_MOVE_7807", LiveRiskPolicy7807.decide(inputs(false, 40.0, 25.0)).reason)
        assertTrue(LiveRiskPolicy7807.costVetoes9729(true, Double.NaN, 5.0))
    }

    private fun seal(proven: Boolean) = SizingQuoteRecheck8153.SealedEconomics8153(
        sizeSol = 0.05, expectedGrossPct = Double.NaN, firstTargetPct = 40.0, costPct = 25.0, impactOneWayPct = 0.5, priceUsd = 1.0,
        atMs = 1_000L, admissionProven9729 = proven)

    @Test fun `the last check before sending keeps that decision and every execution protection`() {
        fun ask(s: SizingQuoteRecheck8153.SealedEconomics8153, impact: Double = 0.5, price: Double = 1.0, lamports: Long = 50_000_000L) =
            SizingQuoteRecheck8153.recheck8153(s, 0.05, lamports, impact, price, 2_000L, price)
        assertNull(ask(seal(true)))
        assertEquals("PRE_BROADCAST_COST_CONSUMES_MOVE_8153", ask(seal(false)))
        assertEquals("PRE_BROADCAST_COST_CONSUMES_MOVE_8153", ask(seal(true), price = 1.2))
        assertEquals("PRE_BROADCAST_SIZE_INFLATED_AFTER_SEAL_8153", ask(seal(true), lamports = 60_000_000L))
        assertEquals("PRE_BROADCAST_PRICE_DISCONTINUITY_8167", ask(seal(true), price = 4.0))
    }
}
