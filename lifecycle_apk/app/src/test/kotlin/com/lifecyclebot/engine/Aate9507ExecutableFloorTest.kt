package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 9505, 14 Dec: a CASHGEN candidate near the executable minimum was refused with
 * ask=0.0515, cap=0.0500461839, stop=8 and cost=3.2111701072495613. These tests replay
 * those risk inputs on an admitted candidate. They do not infer a fill or profit from a gate correction.
 */
class Aate9507ExecutableFloorTest {
    private val equity = 0.166820613
    private val tradeable = 0.16081061300000002
    private val solUsd = 57.87
    private val costPct = 3.2111701072495613

    private fun minimum(account: Double = equity, cash: Double = tradeable, walletCap: Double = 0.06703): Double {
        val riskCap = LiveRiskPolicy7807.executableMinimumCap9507(
            account * LiveRiskPolicy7807.budgetFor("CASHGEN").maxPositionEquityFrac, account)
        return FinalDecisionGate.sealMinimum9507(0.01, 0.05, true, 0.0515, cash, walletCap, riskCap)
    }

    private fun observed(minimum: Double) = LiveRiskPolicy7807.Inputs(
        lane = "CASHGEN", equitySol = equity, upstreamSol = 0.05, execMinSol = minimum,
        planStopPct = 8.0, planFirstTargetPct = 30.0, planTargetPct = 40.0,
        solUsd = solUsd, liquidityUsd = 31.908552598890733 * solUsd / 0.015,
        liveCloses = 1, liveMeanNetPct = -98.6, liveTotalNetSol = -0.0507, liveWrPct = 0.0,
        drawdownFrac = 0.453, laneDailyLossSol = 0.0, governorLossMult = 0.35,
        partialProviderEvidence = false, oracleUnproven = true, laneOpenLive = 0,
        costAtSizePct8153 = { costPct }, tradeableSol8153 = tradeable, laneDeployedSol8153 = 0.0,
        fixedRoundTripSol8169 = 0.0005, admissionProven8319 = true, tradeOneRisk8489 = true,
    )

    @Test fun optionalHeadroomRefusedButPlainFloorPassesTheCompleteRiskDecision() {
        val laneCap = equity * LiveRiskPolicy7807.budgetFor("CASHGEN").maxPositionEquityFrac
        val cap = LiveRiskPolicy7807.executableMinimumCap9507(laneCap, equity)
        assertEquals(0.0500461839, cap, 1e-12)
        assertTrue(0.05 <= cap)
        assertFalse(0.0515 <= cap)

        val padded = LiveRiskPolicy7807.decide(observed(0.0515))
        assertFalse(padded.toString(), padded.open)
        assertEquals("RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835", padded.reason)
        assertEquals(0.05, minimum(), 1e-12)
        // superseded by V5.0.9574 (R142, owner "Small stake"): the route minimum is the fee wall, so this wallet holds
        // more routable slots and its per-position doctrine budget no longer funds a promotion to the old 0.05 floor
        // (CI on 202e699: ROUTE_MIN_PROMOTION_REFUSED_LOSS_BUDGET_8188). The candidate buys at the wall instead.
        // The wall is read from the cost meter / planned fixed costs; a harness with neither keeps the old 0.05 route minimum
        // (the plain floor still opens there, as before R142).
        val plain = LiveRiskPolicy7807.decide(observed(minimum()))
        val wall = com.lifecyclebot.engine.truth.SmallStake9517.wallNow9517()
        if (wall.isFinite() && wall > 0.0) {
            assertFalse(plain.toString(), plain.open)
            assertEquals("ROUTE_MIN_PROMOTION_REFUSED_LOSS_BUDGET_8188", plain.reason)
            val wallMin = FinalDecisionGate.sealMinimum9507(0.01, wall.coerceIn(0.010, 0.05), false, 0.0515, tradeable, 0.06703, cap)
            val atWall = LiveRiskPolicy7807.decide(observed(wallMin))
            assertTrue(atWall.toString(), atWall.open)
            assertTrue(atWall.sizeSol < 0.05)
            assertTrue(atWall.sizeSol <= cap)
        } else {
            assertTrue(plain.toString(), plain.open)
            assertEquals(0.05, plain.sizeSol, 1e-12)
        }
    }

    @Test fun smallerAccountStillCannotBuyThePlainFloor() {
        val smaller = observed(minimum(account = 0.16, cash = 0.154)).copy(equitySol = 0.16, tradeableSol8153 = 0.154)
        val cap = LiveRiskPolicy7807.executableMinimumCap9507(0.16 * 0.25, 0.16)
        assertEquals(0.048, cap, 1e-12)
        val refused = LiveRiskPolicy7807.decide(smaller)
        assertFalse(refused.toString(), refused.open)
        assertEquals("RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835", refused.reason)
    }

    @Test fun actualDepthAndLossWallsStillRefuseThePlainFloor() {
        val thin = LiveRiskPolicy7807.decide(observed(0.05).copy(liquidityUsd = 25.0))
        assertFalse(thin.toString(), thin.open)
        assertEquals("RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835", thin.reason)
        val loss = LiveRiskPolicy7807.decide(observed(0.05).copy(planStopPct = 30.0, planTargetPct = 100.0))
        assertFalse(loss.toString(), loss.open)
        assertEquals("RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835", loss.reason)
        // The same report's MOONSHOT CAP+LOSS case still exceeds the hard loss budget at the plain floor.
        val observedLoss = LiveRiskPolicy7807.decide(observed(minimum()).copy(
            lane = "MOONSHOT", planStopPct = 15.0, planFirstTargetPct = 50.0, planTargetPct = 60.0,
            costAtSizePct8153 = { 13.794554881048516 }))
        assertFalse(observedLoss.toString(), observedLoss.open)
        assertEquals("RISK_SIZE_BELOW_EXECUTABLE_MINIMUM_7835", observedLoss.reason)
    }

    @Test fun cashLaneEnvelopeAndFixedCostRemainBinding() {
        val cash = LiveRiskPolicy7807.decide(observed(0.05).copy(tradeableSol8153 = 0.049))
        assertFalse(cash.toString(), cash.open)
        assertEquals("ROUTE_MIN_EXCEEDS_TRADEABLE_8153", cash.reason)
        val lane = LiveRiskPolicy7807.decide(observed(0.05).copy(laneDeployedSol8153 = 0.04))
        assertFalse(lane.toString(), lane.open)
        assertEquals("ROUTE_MIN_EXCEEDS_LANE_ENVELOPE_8153", lane.reason)
        val fees = LiveRiskPolicy7807.decide(observed(0.05).copy(fixedRoundTripSol8169 = 0.004))
        assertFalse(fees.toString(), fees.open)
        assertEquals("FIXED_COST_DOMINATES_SIZE_8169", fees.reason)
    }

    @Test fun nonFiniteOrEmptyEquityDoesNotFundTheMinimum() {
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0)) {
            assertEquals(0.05, minimum(account = invalid), 1e-12)
            val refused = LiveRiskPolicy7807.decide(observed(minimum(account = invalid)).copy(equitySol = invalid))
            assertFalse("equity=$invalid: $refused", refused.open)
        }
    }

    @Test fun affordableHeadroomAndTheExistingLargerLaneCapRemainAvailable() {
        assertEquals(0.0515, minimum(account = 0.20, cash = 0.194), 1e-12)
        val funded = LiveRiskPolicy7807.decide(observed(minimum(account = 0.20, cash = 0.194))
            .copy(equitySol = 0.20, tradeableSol8153 = 0.194))
        assertTrue(funded.toString(), funded.open)
        assertEquals(0.0515, funded.sizeSol, 1e-12)
        assertEquals(0.30, LiveRiskPolicy7807.executableMinimumCap9507(0.30, 1.0), 1e-12)
    }

    @Test fun optionalHeadroomStillRespectsCashAndWalletCap() {
        assertEquals(0.05, minimum(account = 0.20, cash = 0.0501), 1e-12)
        assertEquals(0.05, minimum(account = 0.20, walletCap = 0.0501), 1e-12)
    }

    @Test fun higherConfiguredAndPaperMinimumsAreUnchanged() {
        assertEquals(0.06, FinalDecisionGate.sealMinimum9507(0.06, 0.05, false, 0.0515, 1.0, 1.0, 1.0), 1e-12)
        assertEquals(0.01, FinalDecisionGate.sealMinimum9507(0.01, 0.0, false, 0.0, 1.0, 0.0, 0.0), 1e-12)
    }
}
