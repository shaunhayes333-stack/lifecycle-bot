package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144 as A
import com.lifecyclebot.engine.truth.RunnerCapture8017 as R
import com.lifecyclebot.engine.truth.RunnerFunnel8297 as F
import org.junit.Assert.*
import org.junit.Test

class RunnerAttributionEvidenceTest {
    private val row = A.Trace8144("AttributionTestMint", "TEST", "SHITCOIN", 310.0, 10000L, 1000L, "PUMP",
        "KNOWN", "CHAIN", 60000L, 20000.0, 2000L, "SHITCOIN:Y:70:ok", "SHITCOIN", "IGNITION",
        "ADMIT:EDGE@MOONSHOT", "SHITCOIN", "REFUSED:SAFETY", "", "", "", 0.001, 2000L, 4.4, true, "CURVE", false)
    private val run = R.Run(row.mint, row.symbol, row.lane, row.markPx, row.detectedAtMs, "")

    @Test fun refusalFromRunnerLaneCannotBeAttributedToAnotherLanesAdmission() {
        val a = R.attribution8297(run, row)
        assertEquals(F.Stage8297.SAFETY, a.stage)
        assertEquals("REFUSED@SHITCOIN", a.gate)
    }
    @Test fun missingRefusalLaneIsNotFilledFromAdmission() {
        assertEquals("REFUSED@UNKNOWN", R.attribution8297(run, row.copy(fdgLane = "")).gate)
    }
    @Test fun differentFdgLaneAndSingleLaneRemainIntact() {
        assertEquals("REFUSED@EXPRESS", R.attribution8297(run, row.copy(fdgLane = "EXPRESS")).gate)
        assertEquals("REFUSED", R.attribution8297(run, row.copy(admission = "ADMIT:EDGE@SHITCOIN")).gate)
    }
    private fun stage(binding: String, downstream: String) = F.attribute8297(false, Double.NaN, 300.0,
        Double.NaN, 0L, 0L, 0L, true, binding, downstream)
    @Test fun downstreamSafetyMustNameTheActualSafetyFinding() {
        val result = stage("DEFER:CHART", "SAFETY_HARD_BLOCK")
        assertEquals(F.Stage8297.SAFETY, result.stage)
        assertEquals("SAFETY_HARD_BLOCK", result.gate)
    }
    @Test fun firstSafetyFindingAndOrdinaryDownstreamStillStand() {
        assertEquals("RUG", stage("RUG:LP", "SAFETY").gate)
        assertEquals("ABORT", stage("DEFER:CHART", "ABORT").gate)
    }
}
