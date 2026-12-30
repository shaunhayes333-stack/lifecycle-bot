package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * V5.0.8200 carried a candidate on the Cortex's STRONG read, priced as the lane's pooled STRONG record.
 * Superseded by V5.0.9923 (R609): owner, 23 Dec 2026, "stop fucking grading and building any code on aggregate fucking
 * data!!!!!! this is a hard fucking rule". The pooled cohort is gone from admission; the stage loss refuses as before.
 */
class Aate8200CortexCarryTest {
    private val losingStage = CandidateAdmission8136.Evidence8136("STAGE", "FRESH_LAUNCH", 80, -12.0, 3.0)

    private fun candidate(gross: Double = 60.0) = CandidateAdmission8136.Candidate8136(
        mint = "m8200", lane = "MOONSHOT", selectedSetup = null,
        stage = "FRESH_LAUNCH", priceAgeMs = 2_000L,
        expectedGrossPct = gross, costPct = 7.8,
        cell = null, stageRecord = losingStage,
    )

    @Test fun theStageLossStillRefusesWithNoCortexCohort() {
        assertEquals("STAGE_PROVEN_LOSING_8136", CandidateAdmission8136.decide8136(candidate()).reason)
    }

    @Test fun admissionReadsNoPooledCortexCohort9923() {
        val adm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertFalse(adm.contains("cortexStrong8200") || adm.contains("KIND_CORTEX_8200"))
        val runner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerAdmission8180.kt").readText()
        assertFalse(runner.contains("cortexStrong8200"))
        val cx = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertFalse(cx.contains("fun strongCohortEvidence8200("))
    }
}
