package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9919 (R608) — CORE waits while its voters wait on the coin's own data. 5.0.9902: Ck1sZx (Supertrump, +6,380 %) was refused
 * CORE_OWN_ENSEMBLE_BELOW_BAR 1 s after birth with every specialist still waiting on its liquidity (core=NO_VOTERS()).
 */
class Aate9919CoreVotersWaitTest {
    private fun op(lane: String, eligible: Boolean, reason: String) =
        SpecialistBrainBridge7542.Opinion(lane, eligible, 10, 10, 0.0, reason, "NONE", "e", "x")

    @Test fun ck1sZxsCoreWaitsWithItsVotersAndACoinTheyReadKeepsTheBar() {
        val g = RunnerGrabLane8343
        val ck1 = listOf(op("SHITCOIN", false, "LANE_LIQ_UNHYDRATED_DEFER_8140_SHITCOIN"), op("EXPRESS", false, "LANE_LIQ_UNHYDRATED_DEFER_8140_EXPRESS"),
            op("MOONSHOT", false, "LANE_LIQ_UNHYDRATED_DEFER_8140_MOONSHOT"), op("PROJECT_SNIPER", false, "PHASE_HANDOFF_8136_BIRTH_TO_SNIPER"))
        val before = g.coreVotersWaitCount9919()
        assertEquals(RunnerGrabLane8343.CORE_VOTERS_WAIT_9919, g.coreYieldReason8343(true, ck1))
        assertEquals(before + 1, g.coreVotersWaitCount9919())
        assertTrue("the hydration re-evaluation asks CORE again when the data lands", ContinuationRead8348.dataDefer8348(RunnerGrabLane8343.CORE_VOTERS_WAIT_9919))
        // MIL's shape: the specialists read it and turned it away on their own numbers: CORE's own bar stands
        val mil = listOf(op("SHITCOIN", false, "THRESHOLD_FAIL:score=21>=15"), op("MOONSHOT", false, "score_21_below_30"), op("EXPRESS", false, "NO_CONTINUATION:0.0%<1.0%"))
        assertEquals(RunnerGrabLane8343.CORE_OWN_BAR_8343, g.coreYieldReason8343(true, mil))
        assertEquals("a specialist took it", "CORE_YIELD_CLEAR_SPECIALIST_OWNER", g.coreYieldReason8343(false, ck1 + op("CORE_HOST", true, "RIDE")))
    }
}
