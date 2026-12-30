package com.lifecyclebot.engine

import com.lifecyclebot.data.CandidateDecision
import com.lifecyclebot.data.StrategyMeta
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** V5.0.9727 — the coin's own admission answers a generic WAIT; a lane's record or streak answers nothing. */
class Aate9727OwnAdmissionFirstTest {
    private fun base(block: String, signal: String = "WAIT", edgeVeto: Boolean = false) = CandidateDecision(
        entryScore = 23.0, exitScore = 0.0, phase = "UNKNOWN", signal = signal, setupQuality = "C", edgeQuality = "C",
        finalQuality = "C", edgePhase = "UNKNOWN", edgeConfidence = 0.0, isOptimalEntry = false, edgeVeto = edgeVeto,
        shouldTrade = false, finalSignal = signal, blockReason = block, qualityPenalty = 1.0, aiConfidence = 50.0,
        meta = StrategyMeta())

    private fun admit(lane: String = "SHITCOIN") = CandidateAdmission8136.decide8136(CandidateAdmission8136.Candidate8136(
        "own9727", lane, "supported", live = true, missingInputs = emptyList(), priceAgeMs = 1_000L,
        expectedGrossPct = 30.0, costPct = 3.0, cell = CandidateAdmission8136.Evidence8136("CELL", "fixture", 60, 20.0, 2.0)))

    @Test fun aCoinsOwnSpecificAdmitSupersedesAGenericWait() {
        val a = admit()
        assertTrue(a.admitted && a.specific)
        for (generic in listOf("Signal is WAIT, not BUY", "All quality gates failed", "Insufficient data: thin_data hist=2", ""))
            assertTrue(generic, OwnAdmissionFirst9727.supersedesWait9727(base(generic), a))
    }

    @Test fun safetyAndAMeasuredPresentNegativeStillStand() {
        val a = admit()
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("HARD BLOCK: Top holder owns 74%"), a))
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("", signal = "SELL"), a))
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("", signal = "HARD_NO_BUY"), a))
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("Edge veto: distribution phase", edgeVeto = true), a))
        assertTrue(OwnAdmissionFirst9727.supersedesWait9727(base("Edge veto: entry timing not optimal", edgeVeto = true), a))
    }

    @Test fun withoutItsOwnAdmitTheCoinIsNotPassed() {
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("All quality gates failed"), null))
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("All quality gates failed"), admit().copy(terminal = Terminal8136.REFUSE)))
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("All quality gates failed"), admit().copy(terminal = Terminal8136.DEFER_DATA)))
        assertFalse(OwnAdmissionFirst9727.supersedesWait9727(base("All quality gates failed"), admit().copy(specific = false)))
    }

    @Test fun theLaneStreakNoLongerDecidesInProduction() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val core = b.substringAfter("private fun laneQualifiedBuyDecisionCore(").substringBefore("CHARACTER-DRIVEN LANE ROUTING")
        assertTrue(core.indexOf("OwnAdmissionFirst9727.supersedesWait9727(") in 1 until core.indexOf("allowProbe7951("))
        assertFalse(core.contains("streakDefense6487"))
        assertTrue(core.indexOf("val runTicket8025") in 1 until core.indexOf("probeShouldEmit6747(\"DUST_PROBE\")"))
        assertFalse(core.contains("cortexSignal8019"))   // V5.0.9923 (R609)
    }
}
