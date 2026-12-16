package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9213 — owner, 3 Dec: "the edge model needs to be rewritten ... we should not be ignoring pump like we do". The edge
 * model forecast negative for 1,060 of 1,073 pump.fun coins on 2 Dec and its highest-ranked fifth ended up / down 41 / 174;
 * its refusal was the largest stopper of armed launch fires inside their own graded window (93 of the fire decisions in
 * the 03:08 session). An armed fire carries its own graded record; the model's refusal is advisory to it.
 */
class Aate9213EdgeModelDoesNotVetoAFireTest {
    private fun cand() = CandidateAdmission8136.Candidate8136(mint = "Fire9213AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump", lane = "MOONSHOT",
        selectedSetup = "IGNITION_5M", expectedGrossPct = 12.0, costPct = 4.0, live = true)
    private fun refused(reason: String) =
        CandidateAdmission8136.Decision8136(CandidateAdmission8136.Terminal8136.REFUSE, reason, true, "IGNITION_5M", -1.0, listOf("t"))

    @Test fun anArmedFireInsideItsWindowIsNotStoppedByTheEdgeModel() {
        for (r in listOf("EDGE_MODEL_NEGATIVE_8537", "CANDIDATE_ADMISSION_8136_EDGE_MODEL_NEGATIVE_8537", "EDGE_FORECAST_LOSS_LIVE_9140",
            "CANDIDATE_ADMISSION_8136_EDGE_FORECAST_LOSS_LIVE_9140")) {
            assertTrue(r, LaneAuthority8577.fireAdvisory9025(r))
            val d = LaneAuthority8577.fireDecision9025(cand(), refused(r), 6.3)
            assertTrue(r, d.admitted); assertEquals("SPECIFIC_EDGE_PROVEN_8136", d.reason)
            assertEquals("the mint's own estimate minus cost is the expected net", 8.0, d.expectedNetPct, 0.0)
            assertTrue(d.trace.any { it.startsWith(LaneAuthority8577.FIRE_TRACE_9025) && it.contains("advisory=$r") })
        }
    }

    @Test fun withoutAFireTheModelsRefusalStandsAndAModelPickIsUnchanged() {
        val noFire = LaneAuthority8577.fireDecision9025(cand(), refused("EDGE_MODEL_NEGATIVE_8537"), null)
        assertFalse("no live fire, no change", noFire.admitted)
        assertFalse("a losing fire record carries nothing", LaneAuthority8577.fireDecision9025(cand(), refused("EDGE_MODEL_NEGATIVE_8537"), -2.0).admitted)
        assertFalse("the model's own pick is not passed past the model", LaneAuthority8577.pickAdvisory9022("EDGE_MODEL_NEGATIVE_8537"))
    }

    @Test fun whatProtectsTheWalletStillStopsAFire() {
        for (r in listOf("CANDIDATE_ADMISSION_8136_SAFETY_REFUSED_8136", "STRUCTURAL_RISK_8136", "BIG_LOSER_8130", "MEME_BUYS_THE_HIGH_8582",
            "DATA_INCOMPLETE_DEFER_8136", "RUGCHECK_PENDING_OR_UNKNOWN", "LP_OWNERSHIP_PROOF_PENDING_8522", "TOP_HOLDER_CONCENTRATION",
            "KILL_SWITCH_7835:MAX_DRAWDOWN")) {
            assertFalse(r, LaneAuthority8577.fireAdvisory9025(r))
            assertFalse(r, LaneAuthority8577.fireDecision9025(cand(), refused(r), 6.3).admitted)
        }
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 319. The edge model does not veto an armed fire (9213)"))
    }
}
