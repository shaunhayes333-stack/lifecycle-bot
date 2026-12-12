package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OpportunityFirst9457
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import com.lifecyclebot.engine.truth.ResearchRows8877
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9461 — fluid from the first trade: learned verdicts graded before they bind, runner rows kept, the hunter's lag learned. */
class Aate9461FluidFromFirstTradeTest {
    @Test fun a_runner_row_that_ends_at_its_high_is_graded_at_its_trail() {
        val runner = JSONObject().put("net", 296.0).put("gross", 300.0).put("peakPct", 300.0).put("minPct", 0.0)
        assertEquals((4.0 * 0.85 - 1.0) * 100.0 - 4.0, ResearchRows8877.rowNet8983(runner), 1e-9)
        val noCost = JSONObject().put("peakPct", 50.0).put("gross", 50.0).put("minPct", 0.0)
        assertEquals((1.5 * 0.85 - 1.0) * 100.0 - ResearchRows8877.FROZEN_COST_PCT_9461, ResearchRows8877.frozenHighNet9461(noCost), 1e-9)
        assertTrue(ResearchRows8877.frozenHighNet9461(JSONObject().put("peakPct", 24.9)).isNaN())
        assertTrue(ResearchRows8877.unpricedLine8992().contains("runnerFrozenAtTrail9461="))
    }

    @Test fun entry_timing_doors_are_record_doors() {
        for (d in PerCoinTruth9256.FLUID_TIMING_9461) assertEquals(d, PerCoinTruth9256.door9256(d))
        assertEquals("CHASING_SPIKE_8065", PerCoinTruth9256.door9256("CANDIDATE_ADMISSION_8136_CHASING_SPIKE_8065"))
        // money safety and data facts stay outside every record
        for (keep in listOf("SAFETY_REFUSED_8136", "STALE_PRICE", "EXECUTION_ECONOMICS_8136", "FREEZE_AUTHORITY"))
            assertEquals(null, PerCoinTruth9256.door9256(keep))
    }

    @Test fun the_pick_lag_allowance_is_learned_from_its_default() {
        val none = List(RunnerHunter9230.LAG_EDGES_MS_9461.size) { Triple(0, Double.NaN, Double.NaN) }
        assertEquals(15_000L, RunnerHunter9230.allowedLagPure9461(15_000L, none))
        // the 15-20 s bucket's own picks pay: it opens; 20-30 s has no record: stops there
        val open20 = none.toMutableList().also { it[2] = Triple(40, 6.0, 2.0) }
        assertEquals(20_000L, RunnerHunter9230.allowedLagPure9461(15_000L, open20))
        // the 10-15 s bucket's own picks lose: the allowance shrinks to 10 s
        val close15 = none.toMutableList().also { it[1] = Triple(40, -6.0, 2.0) }
        assertEquals(10_000L, RunnerHunter9230.allowedLagPure9461(15_000L, close15))
        // under n30 nothing moves
        val thin = none.toMutableList().also { it[2] = Triple(29, 30.0, 1.0) }
        assertEquals(15_000L, RunnerHunter9230.allowedLagPure9461(15_000L, thin))
        assertEquals(0, RunnerHunter9230.lagBucket9461(0L)); assertEquals(5, RunnerHunter9230.lagBucket9461(120_000L))
        assertTrue(RunnerHunter9230.lagLine9460().contains("pickLagLearned9461{allowMs="))
    }

    @Test fun the_target_and_the_fluid_standard_are_reported() {
        val line = OpportunityFirst9457.line9457()
        assertTrue(line.contains(OpportunityFirst9457.TARGET_9461) && line.contains(OpportunityFirst9457.FLUID_9461))
        assertTrue(line.contains("hunterTarget9461{picks n"))
    }

    @Test fun wired_and_recorded() {
        val held = File("src/main/kotlin/com/lifecyclebot/engine/truth/VerdictLedger9455.kt").readText()
        assertTrue(held.contains("heldNoAdvisory9461 family=") && !held.contains("reason = \"HELD_NO_9455_"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
            .contains("PerCoinTruth9256.asideAt9256(\"CHASING_SPIKE_8065\", ts.mint, lane, nowMs)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9461."))
        assertTrue(File("../../docs/forensics/9461-bad-lens-sweep.md").readText().contains("| 9460 |"))
        assertTrue(File("../ci/locked_rules.json").readText().contains("\"id\": \"R108_FLUID_FROM_FIRST_TRADE_9461\""))
    }
}
