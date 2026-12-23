package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Candidate8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Evidence8136
import com.lifecyclebot.engine.truth.EntryEconomics8329
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9707 — owner, 23 Dec 2026 (MASTER LOCKED ENGINEERING EXECUTION DIRECTIVE, rules 3 and 4): a token is never refused
 * because other tokens in its lane lost. The lane-shut refusal (EntryEconomics8329.laneRealisedRefusal8329) refused every
 * live token in a lane whose closes averaged below zero, bar one probe at a time; it now records and returns null, and the
 * live local guard that read its answer (LIVE_LANE_REALISED_LOSING_8325) follows it.
 */
class Aate9707LaneRecordIsNotAVetoTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()

    private val lanes = listOf("SHITCOIN", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "QUALITY", "CORE", "CYCLIC", "CASHGEN")

    private fun cand(lane: String, probe: Boolean) = Candidate8136(
        mint = "MINT9707lane", lane = lane, selectedSetup = "P", regime = "TRENDING", stage = "BASE_START",
        priceAgeMs = 2_000L, expectedGrossPct = 40.0, costPct = 6.0, downsidePct = 15.0,
        expectedGrossBySetup = mapOf("P" to 40.0), setups = listOf(Evidence8136(CandidateAdmission8136.KIND_SETUP, "P", 60, 20.0, 3.0, 0.0)),
        genericScore = 40.0, genericFloor = 30.0, live = true,
        laneRealised8325 = doubleArrayOf(7.0, -9.0), laneProbe8424 = probe,
    )

    @Test fun aLanesLosingClosesNoLongerRefuseAToken() {
        for (lane in lanes) {
            // what production now computes: the lane refusal is always null, so the probe flag is always true
            val d = CandidateAdmission8136.decide8136(cand(lane, probe = true))
            assertNotEquals(lane, CandidateAdmission8136.LIVE_LANE_LOSING_8325, d.reason)
            assertTrue(lane + " " + d.compact, d.admitted)
        }
    }

    @Test fun theLaneShutRefusalNeverReturnsARefusalAndKeepsItsRecord() {
        val eco = src("engine/truth/EntryEconomics8329.kt")
        val body = eco.substringAfter("fun laneRealisedRefusal8329(").substringBefore("// ── 2. pre-broadcast re-quote and chase check ──")
        assertFalse("the shut lane must not hand its refusal back", body.contains("return probe8424"))
        assertTrue(body.contains("LANE_REALISED_RECORD_ONLY_9707_"))
        // the shut rule and the probe's own arithmetic stay: they are the record
        assertTrue(body.contains("val probe8424 = LaneRealisedProbe8424.probe8424(l, mint, closes, s.sinceMs, nowMs) ?: return null"))
        assertTrue(EntryEconomics8329.laneShut8329(3.0, -5.0))
    }

    @Test fun theProductionPathStillMakesTheProbeFlagFromTheRefusal() {
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("laneProbe8424 = live8290 && (try { EntryEconomics8329.laneRealisedRefusal8329(lane, nowMs, ts.mint, AgeProof9001.ageOf9004(ts, nowMs)) == null"))
        assertTrue(adm.contains("tailRefuted8295(c.laneRealised8325) && !c.laneProbe8424) return LIVE_LANE_LOSING_8325"))
    }
}
