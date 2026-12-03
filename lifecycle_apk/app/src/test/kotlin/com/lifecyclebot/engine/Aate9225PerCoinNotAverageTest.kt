package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.PerTokenRank9144
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9225 — owner, 3 Dec 21:42: "buying the wrong waves again ... not grading per coin, still on averages". Ten live
 * buys 18:29-21:13, six closed, six losses (EXPRESS at $145k-$171k caps, MOONSHOT $83k / $158k, SHITCOIN $75k);
 * rolePicks9221 MOONSHOT:ADMITTED_PAST:EDGE_MODEL_NEGATIVE=318. A lane's stage average no longer carries a coin the
 * per-coin rank did not put in its lane's top 20 %.
 */
class Aate9225PerCoinNotAverageTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun cand(live: Boolean = true) = CandidateAdmission8136.Candidate8136(mint = "PerCoin9225AAAAAAAAAAAAAAAAAAAAAAAAAAAAApump",
        lane = "MOONSHOT", selectedSetup = "BASE_BREAK", costPct = 4.0, live = live, stage = "BASE_START")
    private fun admitted(trace: List<String>) = CandidateAdmission8136.Decision8136(CandidateAdmission8136.Terminal8136.ADMIT,
        "SPECIFIC_EDGE_PROVEN_8136", true, "BASE_BREAK", 14.9, trace)
    private val carried = "${LaneAuthority8577.ROLE_TRACE_9221} BASE_START rec=14.9 advisory=EDGE_MODEL_NEGATIVE_8537"
    private val strong = "${PerTokenRank9144.TRACE_9144} verdict=STRONG rank=0.91 lead=MODEL"

    @Test fun aStageAverageCarriesOnlyACoinItsOwnRankPutsOnTop() {
        val d = LaneAuthority8577.rolePerCoin9225(cand(), admitted(listOf("t", carried)))
        assertFalse(d.admitted)
        assertEquals("the refusal it was carried past is restored", "EDGE_MODEL_NEGATIVE_8537", d.reason)
        assertTrue(d.trace.any { it.startsWith("roleNotStrong9225") })
        val priced = LaneAuthority8577.rolePerCoin9225(cand(), admitted(listOf("grossFromRoleStage9223=7.3 stage=BASE_START cost=4.0")))
        assertFalse(priced.admitted); assertEquals(LaneAuthority8577.ROLE_NOT_STRONG_9225, priced.reason)
        assertTrue(LaneAuthority8577.roleNotStrongCount9225() >= 2L)
    }

    @Test fun aStrongCoinAndEveryOtherAdmissionStand() {
        val s = admitted(listOf(carried, strong))
        assertSame(s, LaneAuthority8577.rolePerCoin9225(cand(), s))
        val own = admitted(listOf("${LaneAuthority8577.ROLE_TRACE_9221} BASE_START rec=14.9"))
        assertSame("admitted by the admission itself, not carried", own, LaneAuthority8577.rolePerCoin9225(cand(), own))
        val plain = admitted(listOf("x"))
        assertSame(plain, LaneAuthority8577.rolePerCoin9225(cand(), plain))
        val paper = admitted(listOf(carried))
        assertSame(paper, LaneAuthority8577.rolePerCoin9225(cand(live = false), paper))
        assertFalse(LaneAuthority8577.averageCarriedWithoutRank9225(listOf(carried, "${PerTokenRank9144.TRACE_9144} verdict=STRONG")))
        assertTrue(LaneAuthority8577.averageCarriedWithoutRank9225(listOf(carried, "${PerTokenRank9144.TRACE_9144} verdict=MIDDLE")))
    }

    @Test fun itRunsRightAfterThePerCoinRank() {
        val a = src("engine/truth/CandidateAdmission8136.kt")
        val rank = a.indexOf(".let { PerTokenRank9144.gate9144(ts, candidate, it, nowMs) }")
        val per = a.indexOf(".let { LaneAuthority8577.rolePerCoin9225(candidate, it) }")
        assertTrue(rank > 0 && per > rank && per < a.indexOf(".let { MicroCapHolders9138.gate9138(ts, candidate, it, nowMs) }"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 330. An average never buys a coin on its own (9225)"))
    }
}
