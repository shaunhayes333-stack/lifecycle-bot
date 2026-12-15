package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.MarketCohort8701
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9558ProvenOriginAnswersPriorsTest {
    private fun stat(n: Int, mean: Double, se: Double, lost: Int = 4, suspect: Boolean = false) =
        ForwardReturnLabeler7731.CellStat(key = "ORIGIN8701_OTHER_FRESH_POOL_20K_100K", n60 = n, meanNet60Pct = mean, winRate60 = 0.8,
            runnerRate60 = 0.3, stderr60Pct = se, lost = lost, outlierSuspect8185 = suspect)

    @Test fun the9555CohortsAnswerAndWeakOrLosingOnesDoNot() {
        assertTrue("OTHER_FRESH 20K_100K n763 +34.1 %", MarketCohort8701.answersStat9558(stat(763, 34.1, 4.0)))
        assertTrue("OTHER_FRESH 5K_20K n323 +75.4 %", MarketCohort8701.answersStat9558(stat(323, 75.4, 9.0)))
        assertFalse("proven at one SE but not two", MarketCohort8701.answersStat9558(stat(500, 6.0, 4.0)))
        assertFalse("under 100 labels", MarketCohort8701.answersStat9558(stat(99, 40.0, 3.0)))
        assertFalse("mostly lost marks", MarketCohort8701.answersStat9558(stat(200, 40.0, 3.0, lost = 400)))
        assertFalse("outlier-suspect", MarketCohort8701.answersStat9558(stat(400, 40.0, 3.0, suspect = true)))
        assertFalse("PUMP_FRESH LT5K n1143 -12.4 %", MarketCohort8701.answersStat9558(stat(1143, -12.4, 2.0)))
        assertFalse(MarketCohort8701.answersStat9558(null))
    }

    @Test fun itAnswersOnlyTheLaneWidePriorsAndIsMeasuredAtTheLiveVerdict() {
        val lane = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
            .substringAfter("fun memeEntryRefusal8626(").substringBefore("\n    }\n")
        val hook = lane.indexOf("MarketCohort8701.answersPriors9558(ts, nowMs)")
        assertTrue(hook > 0 && hook < lane.indexOf("val why = if (first8724 in CELL_ANSWERS_8724"))
        assertTrue("the narrower refusals are still read", lane.contains("narrowerRefusal8724(ts, lane.trim().uppercase(), nowMs) ?: return null"))
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("if (mode == \"LIVE\") try { MarketCohort8701.noteLive9558(ts, it.terminal.name, it.reason, nowMs) }"))
        assertTrue(MarketCohort8701.funnelLine9558().startsWith("provenOrigin9558{"))
    }
}
