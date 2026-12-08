package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneScoreAdmission7308
import com.lifecyclebot.engine.HandoffReceiverTasks8153.Block8153
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression coverage for the 8159 admission -> specialist evaluation -> executor authority boundaries. */
class Aate8161AdmissionContinuityTest {
    @Test fun executorScoreIsBoundToMintOwnerModeAndCandidateGeneration() {
        val mint = "aate8161-${System.nanoTime()}"
        LaneScoreAdmission7308.record(
            mint, "MOONSHOT", 72.0, exploration = false,
            candidateVersion = 41L, mode = "LIVE", nowMs = 10_000L,
        )

        assertEquals(72.0, LaneScoreAdmission7308.forExecution(mint, "MOONSHOT", 41L, "LIVE", 10_001L)!!.score, 0.0)
        assertNull(LaneScoreAdmission7308.forExecution(mint, "SHITCOIN", 41L, "LIVE", 10_001L))
        assertNull(LaneScoreAdmission7308.forExecution(mint, "MOONSHOT", 42L, "LIVE", 10_001L))
        assertNull(LaneScoreAdmission7308.forExecution(mint, "MOONSHOT", 41L, "PAPER", 10_001L))
        assertNull(LaneScoreAdmission7308.forExecution(mint, "MOONSHOT", 41L, "LIVE", 10_000L + 10 * 60_000L + 1L))
    }

    @Test fun liveAdmissionAndHandoffTaskCloseOnTheReceiverDecision() {
        val gate = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val tasks = File("src/main/kotlin/com/lifecyclebot/engine/HandoffReceiverTasks8153.kt").readText()
        val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val executor = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

        assertTrue(gate.contains("val admission8136 = admissionForPolicy8871(candidateAdmission, paper, FdgGate8365.shadowOnly8393())"))
        assertTrue(gate.contains("if (supplied != null && !paper && !shadow) supplied"))
        assertTrue(gate.contains("candidateSpecificAdmission8136 = admission8136?.specific == true"))
        // superseded (8480, owner: "no evidence is not proven bad"): the proven-only door this admission cleared is removed
        assertFalse(gate.contains("return \"LIVE_PROVEN_SETUP_ONLY_8059\""))
        // A specific admission still answers advisory priors; it cannot erase a certified compatible
        // negative. Check both paths with the actual decision clock/setup and their precedence.
        HistoricalSourceContracts9330.admissionContinuity(gate)

        val wrapper = bot.substringAfter("private fun laneQualifiedBuyDecision(").substringBefore("private fun laneQualifiedBuyDecisionCore(")
        assertTrue(wrapper.indexOf("val result = laneQualifiedBuyDecisionCore") in 0 until wrapper.indexOf("onNativeCandidate8153"))
        assertTrue(tasks.contains("fun onNativeCandidate8153("))
        assertTrue(tasks.contains("if (shouldTrade) return // the same task will be completed by its actual FDG verdict"))
        assertTrue(tasks.contains("NATIVE_NO_BUY_"))
        assertTrue(tasks.contains("DEFERRED_NATIVE:"))
        assertTrue(tasks.contains("currentVersion == t.version"))
        // V5.0.8198 P0-B — the same lane and generation, now built with the gate's own snapshot score and fluid floor.
        assertTrue(fdg.contains("ts, floorLane7266, candidateVersion = candidateVersion7623,\n                genericScore = effectiveEntryScore7292, genericFloor = canonicalFloor7266,"))
        assertTrue(fdg.contains("?: tradingModeTag?.name ?: \"CORE\""))
        assertTrue(fdg.contains("candidateVersion7623, floorLane7266, candidateAdmission8136"))
        assertTrue(fdg.contains("val authoritativeAdmissionRefusal8136 = candidateAdmission8136?.takeIf"))
        assertTrue(gate.contains("watchFirst7994(ts, lane, nowMs, candidateVersion, admission8136, paper)?.let"))
        assertTrue(gate.contains("liveRefusalCore7970(ts, lane, paper, nowMs, candidateSpecificAdmission8136, genericNative8211, resolvedAdmission, candidateVersion)"))
        assertTrue(fdg.contains("assess8136(ts, lane, candidateVersion = candidateVersion)"))
        assertTrue(fdg.contains("confirmExecution7772(ts.mint, canonicalPrimaryLane6658, candidateVersion7623)"))
        assertTrue(executor.contains("LaneScoreAdmission7308.forExecution("))
        assertEquals(Block8153.DATA, HandoffReceiverTasks8153.classify8153("DATA_INCOMPLETE_DEFER_8136", fit = false, binding = false))
        assertEquals(Block8153.DATA, HandoffReceiverTasks8153.classify8153("TOO_FEW_BARS", fit = false, binding = false))
    }
}
