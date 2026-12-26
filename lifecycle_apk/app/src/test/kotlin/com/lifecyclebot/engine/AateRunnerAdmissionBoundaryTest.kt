package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.RunnerModel8861
import org.junit.Assert.*
import org.junit.Test

class AateRunnerAdmissionBoundaryTest {
    @Test fun neitherTheModelWinNorTheModelLossBelongsToTheMint() {
        val model = Admission.Evidence8136(RunnerModel8861.KIND_8861, "model", 2000, 90.0, 1.0)
        val unknown = model.copy(kind = "unanswered", n = 0, meanPct = Double.NaN)
        for (ret in listOf(90.0, -90.0, Double.NaN)) {
            val pooled = model.copy(meanPct = ret)
            assertNull(Admission.selectMarketEvidence8961(listOf(pooled), 0.0, 1.0))
            assertSame(unknown, Admission.selectMarketEvidence8961(listOf(pooled, unknown), 0.0, 1.0))
        }
    }
}
