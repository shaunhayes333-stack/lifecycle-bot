package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchEdge9275
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9277 — owner, 5 Dec 20:08: "it should change trading tho its over blocking. we have 3 hours of data to prove that".
 * A LIVE launch that passes the launch edge is not stopped by a learned refusal at the admission, the edge gate or the final
 * gate; safety, structure, proofs, critical data, the wallet, liquidity floors, loss locks, danger stages and sizing bind.
 */
class Aate9277LaunchEdgeIsBoughtTest {
    @Test fun learnedRefusalsStandAsideForAPass() {
        for (r in listOf("PER_TOKEN_RANK_LOW_9144", "LIVE_STAGE_UNREAD_8711", "MEME_BUYS_THE_HIGH_8582", "REPEAT_READY_LOSING_9176",
                "ROLE_PICK_NOT_STRONG_PER_COIN_9225", "PER_TOKEN_CAP_BAND_LOSES_9226", "ENTRY_TIMING_WAIT_8347_CONFIRM",
                "NET_EDGE_COIN_TOO_SLOW_8035", "PICKED_SETUP_RECORD_NEGATIVE_8094", "CHASING_SPIKE_8065", "EDGE_MODEL_NEGATIVE_8537",
                "NO_PLAN_WAIT_7739:CURRENT_STAGE_PULLBACK", "CANONICAL_V3_SCORE_FLOOR_7243", "LIVE_DISCIPLINE_8985"))
            assertTrue(r, LaunchEdge9275.edgeAdvisoryPure9277(r, 3.0, 1.5))
    }

    @Test fun safetyDataWalletAndLossLocksStillBind() {
        for (r in listOf("SAFETY_REFUSED_8136", "PRETRADE_HARD_BLOCK_TOP10", "MICRO_CAP_HOLDERS_9138", "DATA_INCOMPLETE_DEFER_8136",
                "BIG_LOSER_8130", "SIZE_NOT_EXECUTABLE_7835", "LANE_LIQ_BELOW_FLOOR", "RUGCHECK_FAILED", "KILL_SWITCH", "STRUCTURAL_RISK_8136",
                "WALLET_RESERVE", "FRESH_LAUNCH_SELL_DOMINANT_TAPE_7737", "UNKNOWN_FUTURE_RULE", "DUMPING_STAGE", "LAUNCH_CREATOR_REPEAT_9275", "LAUNCH_SNIPERS_9275", ""))
            assertFalse(r, LaunchEdge9275.edgeAdvisoryPure9277(r, 3.0, 1.5))
    }

    @Test fun economicsStandsAsideOnlyWhenTheEdgeClearsTheRoundTrip() {
        assertTrue(LaunchEdge9275.edgeAdvisoryPure9277("EXECUTION_ECONOMICS_8136", 3.0, 1.5))
        assertFalse("a thin curve's 20 % round trip", LaunchEdge9275.edgeAdvisoryPure9277("EXECUTION_ECONOMICS_8136", 20.0, 1.5))
        assertFalse("cost unknown", LaunchEdge9275.edgeAdvisoryPure9277("EXECUTION_NET_NONPOSITIVE_8629", Double.NaN, 1.5))
    }

    @Test fun wired() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        val le = src("engine/truth/LaunchEdge9275.kt")
        assertTrue(le.contains("edgePast9277(ts.mint, c, d, nowMs)?.let { return it }"))
        val la = src("engine/truth/LaneAuthority8577.kt")
        assertTrue(la.contains("LaunchEdge9275.passesAtGate9277(reason, admission)) ||   // V5.0.9277"))
        assertTrue(la.contains("return pass || LaunchEdge9275.passesAtGate9277(reason, admission)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 383. The launch edge is bought (9277)"))
    }
}
