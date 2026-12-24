package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BalanceStake9725
import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import com.lifecyclebot.engine.truth.LiveSizingTruth8136
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9725 — R200, owner "17% of balance": the order is a share of the balance; other coins' results do not shrink it. */
class Aate9725BalanceStakeTest {
    private val balance = 0.294

    /** The 24 December wallet: a lane with a long losing record, a losing day, a drawdown and the governor's cut. */
    private fun inputs(lane: String = "SHITCOIN", equity: Double = balance, stake: Double = BalanceStake9725.stakeSol9725(equity),
                       liquidityUsd: Double = 40_000.0, stopPct: Double = 15.0, tradeable: Double = 0.288, laneDeployed: Double = 0.0) =
        LiveRiskPolicy7807.Inputs(
            lane = lane, equitySol = equity, upstreamSol = 0.012, execMinSol = 0.0103, planStopPct = stopPct,
            planFirstTargetPct = 60.0, planTargetPct = 100.0, solUsd = 60.0, liquidityUsd = liquidityUsd,
            liveCloses = 120, liveMeanNetPct = -12.0, liveTotalNetSol = -0.5, liveWrPct = 21.0, drawdownFrac = 0.166,
            laneDailyLossSol = 0.05, governorLossMult = 0.8, partialProviderEvidence = true, oracleUnproven = true, laneOpenLive = 0,
            costAtSizePct8153 = { 6.0 }, tradeableSol8153 = tradeable, laneDeployedSol8153 = laneDeployed,
            fixedRoundTripSol8169 = 0.0005, admissionProven8319 = true, tradeOneRisk8489 = true, balanceStakeSol9725 = stake)

    @Test fun a_losing_lane_and_day_do_not_shrink_the_coins_order() {
        val d = LiveRiskPolicy7807.decide(inputs())
        assertTrue(d.reason, d.open)
        assertEquals(0.17 * balance, d.sizeSol, 1e-9)
        assertTrue(BalanceStake9725.sized9725(d))
        assertEquals("BALANCE_STAKE", LiveSizingTruth8136.bindingConstraintOf8136(inputs(), d))
        // The same coin sized the old way is far smaller.
        assertTrue(LiveRiskPolicy7807.decide(inputs(stake = 0.0)).sizeSol < d.sizeSol * 0.8)
    }

    @Test fun a_setups_winning_record_does_not_raise_it_either() {
        val d = LiveRiskPolicy7807.decide(inputs(stake = 0.02).copy(edgeKellyFrac8057 = 0.25, compoundingCeilingSol8094 = 0.2))
        assertEquals(0.02, d.sizeSol, 1e-9)
        assertFalse("PROVEN_EDGE_COMPOUNDING_SIZE_8057" in d.labels)
    }

    @Test fun it_follows_the_balance_both_ways() {
        assertEquals(0.17 * 0.15, LiveRiskPolicy7807.decide(inputs(equity = 0.15, tradeable = 0.144)).sizeSol, 1e-9)
        assertEquals(0.17 * 0.50, LiveRiskPolicy7807.decide(inputs(equity = 0.50, tradeable = 0.494)).sizeSol, 1e-9)
    }

    @Test fun the_hard_caps_still_bind() {
        assertEquals("the sniper lane's 15 % position cap", 0.15 * balance, LiveRiskPolicy7807.decide(inputs(lane = "PROJECT_SNIPER")).sizeSol, 1e-9)
        assertEquals("cash that can be spent", 0.020, LiveRiskPolicy7807.decide(inputs(tradeable = 0.020)).sizeSol, 1e-9)
        assertTrue("a thin pool", LiveRiskPolicy7807.decide(inputs(liquidityUsd = 100.0)).sizeSol < 0.17 * balance)
        val wide = LiveRiskPolicy7807.decide(inputs(stopPct = 60.0))
        assertTrue("the loss at a wide stop", wide.sizeSol < 0.17 * balance)
        assertTrue(wide.sizeSol * 0.66 <= 0.08 * balance + 1e-9)
        assertTrue("the lane's half of the book", LiveRiskPolicy7807.decide(inputs(laneDeployed = balance * 0.45)).sizeSol <= balance * 0.05 + 1e-9)
    }

    @Test fun an_unknown_balance_and_a_refusal_are_not_a_stake() {
        assertEquals(0.0, BalanceStake9725.stakeSol9725(Double.NaN), 0.0)
        assertEquals(0.0, BalanceStake9725.stakeSol9725(0.0), 0.0)
        assertFalse(BalanceStake9725.sized9725(null))
        assertFalse(BalanceStake9725.sized9725(LiveRiskPolicy7807.decide(inputs().copy(laneOpenLive = 10))))
    }

    @Test fun the_second_buy_is_not_cut_by_the_first() {
        val stake = 0.17 * balance
        val freeAfterOne = balance - stake
        val share = BalanceStake9725.walletShare9725(0.18, stake, freeAfterOne)
        assertTrue(share * freeAfterOne >= stake)
        assertEquals("the configured share is never lowered", 0.25, BalanceStake9725.walletShare9725(0.25, stake, balance), 0.0)
        assertEquals("never more than the cash", 1.0, BalanceStake9725.walletShare9725(0.18, stake, stake / 2), 0.0)
        assertEquals(0.18, BalanceStake9725.walletShare9725(0.18, stake, Double.NaN), 0.0)
    }

    @Test fun the_gate_seals_the_balance_stake_and_only_records_the_pooled_ones() {
        val f = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(f.contains("it.copy(balanceStakeSol9725 = com.lifecyclebot.engine.truth.BalanceStake9725.stakeSol9725(it.equitySol))"))
        assertTrue(f.contains("minOf(risk.sizeSol, depthCap, curveCap)"))
        assertTrue(f.contains("alreadyShaped7925 = priorShaping9320 || balance9725,"))
        assertFalse(f.contains("riskSized = com.lifecyclebot.engine.truth.SmallStake9517.seal9517("))
        assertFalse(f.contains("riskSized = com.lifecyclebot.engine.truth.SetupStake9636.seal9636("))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("BalanceStake9725.line9725()"))
    }
}
