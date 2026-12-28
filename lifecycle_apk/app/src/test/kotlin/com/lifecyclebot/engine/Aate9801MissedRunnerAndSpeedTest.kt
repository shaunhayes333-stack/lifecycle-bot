package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerCapture8017 as R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9801 — a missed runner names its refusal and the lane that gave it (R262); speed is decision to landing (R263). */
class Aate9801MissedRunnerAndSpeedTest {
    @Test fun theDecidingLaneIsNamed() {
        // 6n4ev4 (28 Dec report): runner lane SHITCOIN, EXPRESS qualified and its FDG refused it
        assertEquals("EXPRESS", R.splitLane9801("SHITCOIN", "lane=EXPRESS", "ADMIT:GENERIC_PRIOR_CLEARS_8136@EXPRESS", "EXPRESS"))
        assertEquals("admission's lane when no FDG lane", "MOONSHOT", R.splitLane9801("SHITCOIN", "", "ADMIT:EDGE@MOONSHOT", ""))
        assertNull("one lane: nothing to name", R.splitLane9801("SHITCOIN", "SHITCOIN", "ADMIT:X@SHITCOIN", "SHITCOIN"))
        assertEquals("CANDIDATE_ADMISSION_8136_STRUCTURAL_RISK_8136@MOONSHOT", R.laneGate9801("CANDIDATE_ADMISSION_8136_STRUCTURAL_RISK_8136", "MOONSHOT"))
        assertEquals("NO_BUY_ATTEMPT@EXPRESS", R.laneGate9801("", "EXPRESS"))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerCapture8017.kt").readText()
        assertFalse("no runner is hidden as split lanes", s.contains("Stage8297.UNVERIFIED, \"SPLIT_LANES\")"))
    }

    @Test fun speedIsTheDecisionToItsLanding() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText()
        assertTrue(s.contains("sb.append(\"  0 ACCEPTANCE \").append(try { com.lifecyclebot.engine.truth.ExecTrace9087.line9115() }"))
        assertFalse(s.contains("heard?.let(::heardAcceptanceFault9075)?.let { fixes +="))
    }
}
