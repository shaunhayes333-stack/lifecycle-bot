package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9715 (R195) - a flow or stage read the bot cannot observe is optional for every coin whose price and critical facts are read. */
class Aate9715OptionalFlowTest {
    private val base = CandidateAdmission8136.Candidate8136("m9715", "SHITCOIN", null, live = true,
        entryWait8506 = "FLOW_UNOBSERVED", expectedGrossPct = 20.0, costPct = 4.5, genericScore = 80.0, genericFloor = 15.0)

    @Test fun anUnobservableFlowReadDoesNotParkACoinWhosePriceAndCriticalFactsAreRead() {
        val d = CandidateAdmission8136.decide8136(base) { true }
        assertNotEquals("DATA_INCOMPLETE_DEFER_8136", d.reason)
        assertTrue(d.trace.joinToString(" | "), d.trace.any { it.startsWith("optionalFlow9715=") })
    }

    @Test fun aMissingCriticalFactStillDefers() {
        val d = CandidateAdmission8136.decide8136(base.copy(missingInputs = listOf("quote:UNKNOWN"))) { true }
        assertEquals(CandidateAdmission8136.Terminal8136.DEFER_DATA, d.terminal)
        assertEquals("DATA_INCOMPLETE_DEFER_8136", d.reason)
    }

    @Test fun theOptionalReadIsRecordedAndTheOtherGatesStayInPlace() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").takeIf { it.exists() }
            ?: java.io.File("app/src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt")
        val t = src.readText()
        assertTrue(t.contains("val optionalFlowOnly9715 = c.missingInputs.none(::criticalMissing8170) &&"))
        assertTrue(t.contains("if (!specialist8539 && !edgePick8868 && !optionalFlowOnly9715) {"))
        assertTrue(t.contains("OPTIONAL_FLOW_NO_DEFER_9715_"))
    }
}
