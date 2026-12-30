package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchEdge9275
import com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9275 — owner, 5 Dec 13:34: "if its losing money we need to assess why and develope the correct behaviour so it does
 * make money". A pump.fun launch is bought only when its creator has not launched before on this phone and snipers hold under
 * 10 % of supply; its exit holds everything but stops and safety until a +50 % peak, then while above 60 % of the peak.
 */
class Aate9275LaunchEdgeTest {
    @Test fun theEntryFollowsTheCreatorAndTheSnipers() {
        assertEquals(Verdict9275.PASS, LaunchEdge9275.verdict9275(true, 90_000L, true, 0, 3.0))
        // V5.0.9897 (R20): the creator's own record refuses, never the repeat alone (BIND, NORA: one clean prior launch each).
        assertEquals(Verdict9275.PASS, LaunchEdge9275.verdict9275(true, 90_000L, true, 1, 3.0))
        assertEquals(Verdict9275.PASS, LaunchEdge9275.verdict9275(true, 90_000L, true, 4, 3.0, priorDumps = 1))
        assertEquals(Verdict9275.REPEAT_CREATOR, LaunchEdge9275.verdict9275(true, 90_000L, true, 1, 3.0, priorDumps = 1))
        assertEquals(Verdict9275.REPEAT_CREATOR, LaunchEdge9275.verdict9275(true, 90_000L, true, 25, 0.0, priorDumps = 2))
        assertEquals("a clean repeat creator with snipers waits like a first one", Verdict9275.SNIPERS,
            LaunchEdge9275.verdict9275(true, 90_000L, true, 2, 12.0))
        assertEquals(Verdict9275.SNIPERS, LaunchEdge9275.verdict9275(true, 90_000L, true, 0, 10.0))
        assertEquals(Verdict9275.TOO_YOUNG, LaunchEdge9275.verdict9275(true, 20_000L, true, 0, 3.0))
        assertEquals(Verdict9275.UNSEEN, LaunchEdge9275.verdict9275(true, 90_000L, false, 0, Double.NaN))
        assertEquals(Verdict9275.UNSEEN, LaunchEdge9275.verdict9275(true, 90_000L, true, 0, Double.NaN))
        assertEquals("off pump.fun", Verdict9275.NOT_LAUNCH, LaunchEdge9275.verdict9275(false, 90_000L, true, 5, 50.0))
        assertEquals("past its hour", Verdict9275.NOT_LAUNCH, LaunchEdge9275.verdict9275(true, 3_600_000L, true, 5, 50.0))
        assertEquals("unknown birth", Verdict9275.NOT_LAUNCH, LaunchEdge9275.verdict9275(true, null, true, 5, 50.0))
    }

    @Test fun theExitHoldsTheTailButNeverAStop() {
        val min = 60_000L
        // before a +50 % peak: profit locks, trails and culls are held above -10 % for the hour
        assertTrue(LaunchEdge9275.holdsPure9275("RAPID_TRAILING_STOP", 14.0, 30.0, 2 * min, false))
        assertTrue(LaunchEdge9275.holdsPure9275("PEAK_CAPTURE_TRAIL_6394_peak8_now0", 0.0, 8.0, 2 * min, false))
        assertTrue(LaunchEdge9275.holdsPure9275("DEAD_MONEY_CULL_7388", -2.0, 4.0, 30 * min, false))
        assertTrue(LaunchEdge9275.holdsPure9275("RAPID_FLUID_STOP", -8.0, 1.0, 2 * min, false))
        assertFalse("at the plan's stop", LaunchEdge9275.holdsPure9275("RAPID_FLUID_STOP", -10.5, 1.0, 2 * min, false))
        assertFalse("the hour is up", LaunchEdge9275.holdsPure9275("DEAD_MONEY_CULL_7388", -2.0, 4.0, 61 * min, false))
        // stops, safety and tier 1 always pass
        for (r in listOf("STRICT_SL_-4", "TICK_HARD_FLOOR_-11PCT", "THIN_LIQ_EARLY_RUG_BACKSTOP_-10", "CATASTROPHIC_STOP_LOSS_OVERRUN",
                "MANUAL", "LIQUIDITY_DRAIN_EXIT", "DEV_DUMP_EXIT", "KILL_SWITCH"))
            assertFalse(r, LaunchEdge9275.holdsPure9275(r, -5.0, 2.0, 2 * min, false))
        assertFalse("tier 1", LaunchEdge9275.holdsPure9275("RAPID_TRAILING_STOP", 14.0, 30.0, 2 * min, true))
        // from a +50 % peak: held while above 60 % of the peak multiple, the hour no longer closes it
        assertTrue(LaunchEdge9275.holdsPure9275("RAPID_PEAK_LOCK_BREACH_4301_peak24_now20", 120.0, 200.0, 90 * min, false))
        assertFalse(LaunchEdge9275.holdsPure9275("RUNNER_DOCTRINE_TRAIL_8630", 79.0, 200.0, 10 * min, false))   // 1.79 < 0.6 x 3.0
        assertTrue(LaunchEdge9275.holdsPure9275("RUNNER_DOCTRINE_TRAIL_8630", -5.0, 55.0, 10 * min, false))     // 0.95 > 0.6 x 1.55
    }

    @Test fun onlyAPositionBoughtOnAPassRides() {
        val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"
        val d = com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136(
            com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136.ADMIT, "LAUNCH_EDGE_ADMIT_9277", true,
            "LAUNCH", 12.95, listOf("launchEdge9277 advisory=PER_TOKEN_RANK_LOW_9144"), "LAUNCH_EDGE_9277", 3.0, 0.05)
        val book = com.lifecyclebot.engine.truth.AdmissionEdge8180
        book.note8180("LIVE", mint, "MOONSHOT", 7, d, 1000)
        val proof = book.proof8198("LIVE", mint, "MOONSHOT", 7, 1010)!!
        assertTrue(proof.launchEdge9278 && proof.specificEdge)
        assertEquals(null, book.proof8198("PAPER", mint, "MOONSHOT", 7, 1010))
        assertEquals(null, book.proof8198("LIVE", mint, "EXPRESS", 7, 1010))
        assertEquals(null, book.proof8198("LIVE", mint, "MOONSHOT", 8, 1010))
        assertFalse(LaunchEdge9275.holdsPure9275("SPIKE_CAPTURE_7943_T3_1002PCT", 1002.0, 1030.0, 30000L, false))
        assertTrue(LaunchEdge9275.holdsPure9275("RAPID_TRAILING_STOP", 1002.0, 1030.0, 30000L, false))
    }

    @Test fun thousandPercentRunnerBanksAfterTwoDistinctBreaches() {
        val key = "test-launch-edge-9278"
        fun due(pnl: Double, at: Long) = RunnerDoctrine8584.trailDue8759(key, "MOONSHOT", pnl, 1100.0, at, launchEdge9278 = true)
        assertFalse(due(1100.0, 1000L))
        assertFalse(due(1100.0, 2000L))
        assertFalse(due(650.0, 3000L))
        assertFalse(due(610.0, 4000L))
        assertFalse(due(610.0, 4000L))
        assertTrue(due(605.0, 5000L))
    }

    @Test fun wired() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        val launch = adm.indexOf(".let { LaunchEdge9275.gate9275(ts, candidate, it, nowMs) }")
        val observation = adm.indexOf("ShortObservation9884.review(ts, nowMs)")
        val publish = adm.indexOf("noteDecision8144(ts.mint, candidate.lane, candidate, it, version")
        assertTrue(launch >= 0 && launch < observation && observation < publish)
        assertTrue(src("engine/Executor.kt").contains("(try { com.lifecyclebot.engine.truth.LaunchEdge9275.holds9275(ts, reason, door) } catch (_: Throwable) { false }) ||"))  // V5.0.9336 — then the lane's own exit, then the doctrine
        assertTrue(src("engine/TradePath9074.kt").contains("LaunchEdge9275.statusLine9275()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 381. The launch edge: who launched it, and holding the tail (9275)"))
    }

    @org.junit.Test fun aPassingLaunchIsFollowedToItsStop9436() {
        val e = com.lifecyclebot.engine.truth.LaunchEdge9275
        e.resetForTest9275()
        val t0 = 1_800_000_000_000L
        e.noteDownstream9436("NotPassed9436", "FDG", "X", t0)
        org.junit.Assert.assertTrue("a coin the rule never passed is not followed", e.passFunnel9436().contains("after{-}"))
        e.notePass9436("Passed9436", t0)
        e.noteDownstream9436("Passed9436", "FDG", "CANONICAL_V3_SCORE_FLOOR_7243", t0 + 5_000L)
        e.noteDownstream9436("Passed9436", "FDG", "CANONICAL_V3_SCORE_FLOOR_7243", t0 + 9_000L)
        e.noteDownstream9436("Passed9436", "GATE", "late", t0 + 2 * 3_600_000L)
        val line = e.passFunnel9436()
        org.junit.Assert.assertTrue(line, line.startsWith("launchPass9436{coins=1 ") && line.contains("FDG:CANONICAL_V3_SCORE_FLOOR_7243=1") && !line.contains("GATE:late"))
        org.junit.Assert.assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("LaunchEdge9275.passFunnel9436()"))
        e.resetForTest9275()
    }

    @org.junit.Test fun aPassedLaunchIsNotChargedTheBandGapTwice9437() {
        val e = com.lifecyclebot.engine.truth.LaunchEdge9275
        e.resetForTest9275()
        val t0 = 1_800_000_000_000L
        org.junit.Assert.assertFalse("a coin the rule has not passed is charged as before", e.gapExempt9437("Unpassed9437", t0))
        e.notePass9436("Passed9437", t0)
        org.junit.Assert.assertTrue(e.gapExempt9437("Passed9437", t0 + 60_000L))
        org.junit.Assert.assertFalse("only for its launch hour", e.gapExempt9437("Passed9437", t0 + 2 * 3_600_000L))
        val le = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchEdge9275.kt").readText()
        val body = le.substringAfter("private fun edgePast9277(").substringBefore("fun passesAtGate9277(")
        org.junit.Assert.assertTrue("safety, structure, critical data, staleness and danger stages come before the verdict",
            body.indexOf("c.safetyRefusal.isNullOrBlank()") < body.indexOf("verdictOf9275(mint, nowMs)") &&
            body.indexOf("verdictOf9275(mint, nowMs)") < body.indexOf("notePass9436(mint, nowMs)") &&
            body.indexOf("notePass9436(mint, nowMs)") < body.indexOf("NetEdge8030.entryClears8030(EDGE_GROSS_PCT_9277, c.costPct, c.costMargin8391)"))
        org.junit.Assert.assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/NetEdge8030.kt").readText().contains("LaunchEdge9275.gapExempt9437(mint, nowMs)"))
        e.resetForTest9275()
    }
}
