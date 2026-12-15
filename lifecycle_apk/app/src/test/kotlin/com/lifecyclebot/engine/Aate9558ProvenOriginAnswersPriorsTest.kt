package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** R155: keep origin attribution for research without restoring the withdrawn 9558 shortcut. */
class Aate9558ProvenOriginAnswersPriorsTest {
    private fun src(name: String) =
        File("src/main/kotlin/com/lifecyclebot/engine/$name.kt").readText()

    @Test fun retiredOriginCohortShortcutIsNotReintroduced() {
        val cohort = src("truth/MarketCohort8701")
        val lane = src("truth/LaneAuthority8577")
        val admission = src("truth/CandidateAdmission8136")
        val diagnosis = src("DiagnosisBrief8438")
        val retired = Regex("\\b(answersStat9558|answersPriors9558|noteLive9558|funnelLine9558)\\s*\\(")
        for (source in listOf(cohort, lane, admission, diagnosis)) {
            assertFalse("The withdrawn origin-cohort permit/funnel must not have callers or definitions",
                source.lineSequence().filterNot { it.trimStart().startsWith("//") }
                    .any { retired.containsMatchIn(it) })
        }
    }

    @Test fun originAttributionAndNarrowerEntryRefusalsRemain() {
        val cohort = src("truth/MarketCohort8701")
        assertTrue("Keep filing same-coin forward evidence in its proper cohort",
            cohort.contains("fun claim8701(") && cohort.contains("return cohortOf8717(ts, nowMs)"))
        val entry = src("truth/LaneAuthority8577").substringAfter("fun memeEntryRefusal8626(")
            .substringBefore("\n    }")
        assertTrue("Keep inspecting narrower entry refusals",
            entry.contains("narrowerRefusal8724(ts, lane.trim().uppercase(), nowMs) ?: return null"))
    }
}
