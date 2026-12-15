package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9221 — owner, 3 Dec: each lane trades its own role; the veto wall comes back to what keeps money safe. 12:50 on
 * 5.0.9216: MOONSHOT qualified 122, final gate 4 / 81, bought 0; EXPRESS 99, 0 / 70; SHITCOIN 64, 0 / 50; the lanes' own
 * stage records BASE +13.4 % .. +20.3 % on n360 .. n1178, every other stage negative.
 */
class Aate9221EachLaneTradesItsRoleTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun cand(stage: String = "BASE_START", qualified: Boolean = true, live: Boolean = true) =
        CandidateAdmission8136.Candidate8136(mint = "Role9221AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump", lane = "MOONSHOT", selectedSetup = "BASE_BREAK",
            expectedGrossPct = 12.0, costPct = 4.0, live = live, stage = stage, genericScore = 60.0, genericFloor = 40.0,
            nativeQualified8213 = qualified, nativeSetup8213 = if (qualified) "BASE_BREAK" else null)
    private fun refused(reason: String, net: Double = -1.0) =
        CandidateAdmission8136.Decision8136(CandidateAdmission8136.Terminal8136.REFUSE, reason, true, "BASE_BREAK", net, listOf("t"))
    private fun rec(n: Int = 1173, mean: Double = 14.9, se: Double = 1.8) =
        ForwardReturnLabeler7731.CellStat("STAGE|MOONSHOT|BASE_START", n, mean, 0.2, 0.19, se, 0)

    @Test fun aLaneQualifiedCoinAtAStageItsOwnRecordProvesPassesTheLearnedRefusals() {
        for (r in listOf("EDGE_MODEL_NEGATIVE_8537", "EXECUTION_ECONOMICS_8136", "TIMING_RECORD_NEGATIVE_8094", "CHASING_SPIKE_8065",
            "LIVE_SOURCE_PROVEN_LOSING_8536", "NO_PLAN_WAIT_7739:CURRENT_STAGE_BASE", "CANONICAL_V3_SCORE_FLOOR_7243", "WATCH_FIRST_7994")) {
            val d = LaneAuthority8577.roleDecision9221(cand(), refused(r), rec())
            assertTrue(r, d.admitted); assertEquals("SPECIFIC_EDGE_PROVEN_8136", d.reason)
            assertEquals("the token owns the expected net", 8.0, d.expectedNetPct, 0.0)
            assertTrue(d.trace.any { it.startsWith(LaneAuthority8577.ROLE_TRACE_9221) && it.contains("BASE_START") && it.contains("advisory=$r") })
            assertTrue("and passes the edge gate's learned doors", LaneAuthority8577.rolePassesAtGate9221("TIMING_RECORD_NEGATIVE_8094", d))
            assertTrue("and the final gate's", LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", true, d.trace))
            assertTrue("and the entry-state priors", LaneAuthority8577.entryStateAdvisory9043("LIVE_SETUP_LOSES_8714", d))
        }
    }

    @Test fun roleHistoryCannotSupplyTheMissingOrExpensiveTokenMove() {
        val d = refused("EXECUTION_ECONOMICS_8136")
        for (gross in listOf(Double.NaN, 1.0, 5.9)) {
            val out = LaneAuthority8577.roleDecision9221(cand().copy(expectedGrossPct = gross), d, rec(mean = 100.0))
            assertFalse(out.admitted)
            assertEquals(d.reason, out.reason)
            assertFalse(LaneAuthority8577.rolePassesAtGate9221("TIMING_RECORD_NEGATIVE_8094", out))
        }
        assertFalse(LaneAuthority8577.roleDecision9221(cand(), d.copy(chosenSetup = "OTHER"), rec()).admitted)
        val other = cand().copy(expectedGrossBySetup = mapOf("OTHER" to 8.0))
        val answered = LaneAuthority8577.roleDecision9221(other, d.copy(chosenSetup = "OTHER"), rec())
        assertTrue(answered.admitted)
        assertEquals(4.0, answered.expectedNetPct, 0.0)
    }

    @Test fun safetyTheHighDataTheDoorsProofsAndDangerStagesStillBind() {
        for (r in listOf("CANDIDATE_ADMISSION_8136_SAFETY_REFUSED_8136", "TOP_HOLDER_CONCENTRATION", "LP_OWNERSHIP_PROOF_PENDING_8522",
            "RUGCHECK_PENDING_OR_UNKNOWN", "DATA_INCOMPLETE_DEFER_8136", "MEME_BUYS_THE_HIGH_8582", "KILL_SWITCH_EQUITY_UNAVAILABLE_7835", "SOME_OTHER_RULE"))
            assertFalse(r, LaneAuthority8577.roleDecision9221(cand(), refused(r), rec()).admitted)
        val admitted = LaneAuthority8577.roleDecision9221(cand(), refused("EDGE_MODEL_NEGATIVE_8537"), rec())
        assertFalse(LaneAuthority8577.rolePassesAtGate9221("MEME_BUYS_THE_HIGH_8582", admitted))
        assertFalse(LaneAuthority8577.fireWindowAnswers9074("NO_PLAN_WAIT_7739:CURRENT_STAGE_DUMPING", true, admitted.trace))
        for (s in listOf("DUMPING", "RUG_PRONE", "PEAK_EXHAUSTION", "UNKNOWN", ""))
            assertNull(s, LaneAuthority8577.roleRecord9221(s, 5_000, 20.0, 1.0))
    }

    @Test fun onlyAProvenStageRecordOfTheLanesOwnQualifiedCoinMakesARolePick() {
        val d0 = refused("EDGE_MODEL_NEGATIVE_8537")
        assertEquals("the lane's own scorer did not qualify it", d0, LaneAuthority8577.roleDecision9221(cand(qualified = false), d0, rec()))
        assertEquals("paper is not changed", d0, LaneAuthority8577.roleDecision9221(cand(live = false), d0, rec()))
        assertEquals("no record", d0, LaneAuthority8577.roleDecision9221(cand(), d0, null))
        assertEquals("too few", d0, LaneAuthority8577.roleDecision9221(cand(), d0, rec(n = LaneAuthority8577.ROLE_MIN_N_9221 - 1)))
        assertEquals("not 2 SE above zero", d0, LaneAuthority8577.roleDecision9221(cand(), d0, rec(mean = 3.0, se = 1.6)))
        assertEquals("a losing stage", d0, LaneAuthority8577.roleDecision9221(cand(stage = "FRESH_LAUNCH"), d0, rec(mean = -15.6)))
        assertEquals(3.3, LaneAuthority8577.roleRecord9221("BASE_START", 60, 3.3, 1.6)!!, 0.0)
        assertFalse("not admitted", LaneAuthority8577.rolePassesAtGate9221("CHASING_SPIKE_8065", d0))
        assertFalse(LaneAuthority8577.rolePassesAtGate9221("CHASING_SPIKE_8065", null))
        assertTrue(LaneAuthority8577.roleLine9221().startsWith("rolePicks9221[min n60 {"))
    }

    @Test fun theRolePickIsWiredIntoTheAdmissionAndBothGates() {
        val a = src("engine/truth/LaneAuthority8577.kt")
        assertTrue(a.contains("val d0 = roleDecision9221(c, d0In9221)"))
        assertTrue(a.indexOf("val d0 = roleDecision9221(c, d0In9221)") < a.indexOf("val d = fireDecision9025(c, pickDecision9022(c, d0))"))
        assertTrue(a.contains("rolePassesAtGate9221(reason, admission)   // V5.0.9221"))
        // superseded by V5.0.9222 — the final gate answers the model's pick too; was "...startsWith(ROLE_TRACE_9221) }"
        assertTrue(a.contains("trace.none { it.startsWith(FIRE_TRACE_9025) || it.startsWith(ROLE_TRACE_9221) || it.startsWith(PICK_TRACE_9022) }"))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("LaneAuthority8577.roleLine9221()"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 327. Each lane trades its own role (9221)"))
    }
}
