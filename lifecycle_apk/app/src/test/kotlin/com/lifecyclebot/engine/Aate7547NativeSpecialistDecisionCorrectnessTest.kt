package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate7547NativeSpecialistDecisionCorrectnessTest {
    private fun src(path:String)=File("src/main/kotlin/com/lifecyclebot/"+path).readText()

    @Test fun treasury_neutral_defaults_cannot_become_executable_probe() {
        val s=src("engine/TreasuryBrain.kt")
        // V5.0.9894 (R903) — superseded pins: the setup proof is now read from dated observations (TreasuryBrain.evaluate9894),
        // the liquidity from the native read; neutral defaults still cannot become an executable probe.
        assertTrue(s.contains("val setupConfirmed = momentumOk && pressureOk && historyOk && liquidityOk && clean"))
        assertTrue(s.contains("NO_CONFIRMED_SCALP_SETUP_7547"))
        assertTrue(s.contains("val liquidityOk = liquidity >= 10_000.0"))
        assertTrue(s.indexOf("if (!setupConfirmed)") < s.indexOf("score >= 50.0 -> \"PROBE_SCALP\""))
    }

    @Test fun cyclic_negative_memory_shapes_floor_instead_of_tombstoning_lane() {
        val s=src("engine/CyclicTradeEngine.kt")
        assertFalse(s.contains("if(badExp||danger)return CandidateOpinion7542"))
        val p = CyclicEntryPolicy8527
        assertEquals(38.0, p.memoryFloor8527(38.0, false, false), 0.0)
        assertEquals(43.0, p.memoryFloor8527(38.0, true, false), 0.0)
        assertEquals(43.0, p.memoryFloor8527(38.0, false, true), 0.0)
        assertEquals(48.0, p.memoryFloor8527(38.0, true, true), 0.0)
        assertTrue(p.scoreAllows8527(48.0, 38.0, true, true))
        assertFalse(p.scoreAllows8527(47.0, 38.0, true, true))
        assertTrue(s.contains("CyclicEntryPolicy8527.scoreAllows8527(score.toDouble(), baseFloor, badExp, danger)"))
        assertTrue(s.contains("ringScoreEligible8527(ts, effectiveMinScore)"))
        assertTrue(s.contains("ringScoreEligible8527(ts, probeFloor)"))
        assertFalse(s.contains("!(expReject || danger)"))
        assertTrue(s.contains("CYCLIC_NEGATIVE_EXPECTANCY_SOFT_SHAPE_7547"))
    }

    @Test fun native_brain_cache_tracks_fast_strategy_evidence() {
        val s=src("engine/SpecialistBrainBridge7542.kt")
        // V5.0.7551 — native brains read signed % momentum from
        // ts.lastPriceChange5m (not the TokenState.momentum score), so that is
        // the momentum input the cache identity must carry.
        listOf(
            "ts.lastPriceChange5m","ts.volatility","ts.topHolderPct","ts.meta.momScore",
            "ts.meta.pressScore","ts.meta.velocityScore","ts.meta.emafanAlignment",
            "ts.meta.exhaustion","ts.meta.spikeDetected","ts.safety.firstBlockSupplyPct",
            "ts.sentiment.score","ts.toolAffinity.hashCode()"
        ).forEach { assertTrue("missing fingerprint input: $it", s.contains(it)) }
    }
}
