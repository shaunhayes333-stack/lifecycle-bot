package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9917 (R606) — owner, 31 Dec: "the Cortex is garbage". It refuses nothing at the decision gate and never assesses there. */
class Aate9917CortexNoVetoTest {
    private fun src(p: String) = sequenceOf("src/main/kotlin/com/lifecyclebot/$p", "app/src/main/kotlin/com/lifecyclebot/$p").map(::File).first { it.exists() }.readText()

    @Test fun theCortexAnswersNullInEveryModeAndCountsWhatItWouldHaveRefused() {
        val c = src("engine/cortex/Cortex7885.kt")
        val body = c.substringAfter("fun entryRefusal(ts: TokenState, laneRaw: String, paper: Boolean): String? {").substringBefore("\n    }\n")
        assertTrue(body.trimEnd().endsWith("return null"))
        assertFalse("no refusal string is returned", Regex("return \"").containsMatchIn(body))
        assertFalse("no assess on the decision path", body.contains("assess(ts, laneRaw)"))
        assertTrue(body.contains("cachedOrSchedule(ts, laneRaw)"))
        assertTrue(body.contains("ADVISORY_WOULD_REFUSE_"))
        assertFalse(c.contains("CORTEX_8522_OPERATOR_INVERSE_OPPORTUNITY_"))
    }
}
