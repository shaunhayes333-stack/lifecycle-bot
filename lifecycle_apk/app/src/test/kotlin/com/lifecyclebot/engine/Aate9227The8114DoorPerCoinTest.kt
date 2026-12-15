package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9227 — owner, 3 Dec 22:07: "the last version that actually traded with quality returns was around apk v5.0.8112 ...
 * I want how it traded". 8113 / 8114 bought a coin whose fired setup was proven in its lane (30+ labels, mean - SE > 0).
 * On the owner's research rows, 1 Dec proven setups applied to 2 Dec coins with a forecast >= 0 under $100k: n58 +30.5 %,
 * 74 % win. A proven setup is now a role pick, and the per-coin rank (9225) and cap band (9226) still judge the coin.
 */
class Aate9227The8114DoorPerCoinTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun ev(id: String, n: Int, mean: Double, se: Double, suspect: Boolean = false) =
        CandidateAdmission8136.Evidence8136("SETUP", id, n, mean, se, suspect8290 = suspect)
    private fun cand(setups: List<CandidateAdmission8136.Evidence8136>, stage: String = "BASE_START", live: Boolean = true) =
        CandidateAdmission8136.Candidate8136(mint = "Door9227AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump", lane = "EXPRESS",
            selectedSetup = "LAUNCH_CONTINUATION", expectedGrossPct = 12.0, costPct = 4.0, live = live, stage = stage, genericScore = 60.0, genericFloor = 40.0,
            nativeQualified8213 = true, nativeSetup8213 = "LAUNCH_CONTINUATION", setups = setups)
    private fun refused(reason: String) =
        CandidateAdmission8136.Decision8136(CandidateAdmission8136.Terminal8136.REFUSE, reason, true, "LAUNCH_CONTINUATION", -1.0, listOf("t"))
    private val proven = ev("LAUNCH_CONTINUATION", 162, 12.7, 4.8)

    @Test fun theDoorReadsAsIn8114() {
        assertTrue(LaneAuthority8577.setupProves9227(proven))
        assertFalse("29 labels", LaneAuthority8577.setupProves9227(ev("X", 29, 20.0, 1.0)))
        assertFalse("mean - SE <= 0", LaneAuthority8577.setupProves9227(ev("X", 100, 3.0, 3.0)))
        assertFalse("outlier-suspect", LaneAuthority8577.setupProves9227(ev("X", 100, 30.0, 2.0, suspect = true)))
        val best = LaneAuthority8577.setupPick9227(cand(listOf(ev("A", 40, 9.0, 4.0), proven, ev("B", 200, -3.0, 1.0))))
        assertEquals("the highest mean - SE", "LAUNCH_CONTINUATION", best?.id)
        assertEquals(null, LaneAuthority8577.setupPick9227(cand(listOf(proven), stage = "DUMPING")))
    }

    @Test fun aProvenSetupIsARolePickWithNoStageRecord() {
        val d = LaneAuthority8577.roleDecision9221(cand(listOf(proven)), refused("EDGE_MODEL_NEGATIVE_8537"), null)
        assertTrue(d.admitted)
        assertTrue(d.trace.any { it.startsWith("${LaneAuthority8577.ROLE_TRACE_9221} SETUP:LAUNCH_CONTINUATION") && it.contains("advisory=EDGE_MODEL_NEGATIVE_8537") })
        assertEquals("the token owns the expected net", 8.0, d.expectedNetPct, 0.0)
        // the never-list still binds; paper and an unproven setup change nothing
        assertFalse(LaneAuthority8577.roleDecision9221(cand(listOf(proven)), refused("SAFETY_REFUSED_8136"), null).admitted)
        val d0 = refused("EDGE_MODEL_NEGATIVE_8537")
        assertEquals(d0, LaneAuthority8577.roleDecision9221(cand(listOf(proven), live = false), d0, null))
        assertEquals(d0, LaneAuthority8577.roleDecision9221(cand(listOf(ev("X", 100, 3.0, 3.0))), d0, null))
    }

    @Test fun thePerCoinRankStillJudgesIt() {
        // a setup pick carried past a refusal is an average carry: without a STRONG per-coin rank 9225 restores the refusal
        val d = LaneAuthority8577.roleDecision9221(cand(listOf(proven)), refused("EDGE_MODEL_NEGATIVE_8537"), null)
        assertTrue(LaneAuthority8577.averageCarriedWithoutRank9225(d.trace))
        assertFalse(LaneAuthority8577.rolePerCoin9225(cand(listOf(proven)), d).admitted)
        assertTrue(src("engine/truth/LaneAuthority8577.kt").contains("val setup9227 = if (stageRec == null) setupPick9227(c) else null"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 332. The 8114 door, graded per coin (9227)"))
    }
}
