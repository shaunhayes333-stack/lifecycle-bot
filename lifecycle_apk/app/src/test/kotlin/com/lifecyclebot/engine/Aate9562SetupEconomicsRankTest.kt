package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136 as A
import com.lifecyclebot.engine.truth.StrategyRank8153 as R
import org.junit.Assert.*
import org.junit.Test

class Aate9562SetupEconomicsRankTest {
    private val selected = "FIRST_PULLBACK"
    private val alternate = "BREAKOUT_RUNNER"
    private fun e(id: String, mean: Double) = A.Evidence8136(A.KIND_SETUP, id, 60, mean, 2.0)
    private fun candidate(alternateCohortMean: Double, alternateGross: Double) = A.Candidate8136(
        mint = "C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump",
        lane = "EXPRESS", selectedSetup = selected, expectedGrossPct = 12.0, costPct = 3.0,
        costSizeSol = 0.05, genericScore = 70.0, genericFloor = 40.0, priceAgeMs = 10,
        live = true, nativeSetup8213 = selected, nativeQualified8213 = true, liveEdge8114 = "CHART_BUY",
        setups = listOf(e(selected, 25.0), e(alternate, alternateCohortMean)),
        expectedGrossBySetup = mapOf(alternate to alternateGross), firedSetups8528 = setOf(selected, alternate),
    )

    @Test fun unrelatedSetupMeanCannotReplaceExecutableCurrentMintWithUnexecutableAlternative() {
        for (history in listOf(24.0, 26.0)) {
            // LanePlaybook carries its measured timing adjustment; the admission rerank does not.
            val initial = R.select8153(selected, listOf(
                R.Option8153(selected, 60, 25.0, 2.0, entryTimingAdjustment8528 = 2.0),
                R.Option8153(alternate, 60, history, 2.0, entryTimingAdjustment8528 = -2.0)), 3.0)
            assertEquals(selected, initial.id)
            val c = candidate(history, 1.0)
            assertTrue(A.nativeQualifiedClears8259(c, c.expectedGrossPct))
            assertEquals(selected, A.bestSetup8153(c)?.id)
            val d = A.decide8136(c) { false }
            assertTrue(d.trace.toString(), d.admitted)
            assertEquals(selected, d.chosenSetup)
            assertEquals(9.0, d.expectedNetPct, 0.0)
        }
    }

    @Test fun validFiredAlternativeAndBindingLossStillWork() {
        val pays = candidate(90.0, 20.0)
        // Neither a larger estimated gross nor larger pooled mean is an instruction to discard a still-active native setup.
        assertEquals(selected, A.decide8136(pays) { false }.chosenSetup)
        val nativeLoses = pays.copy(setups = listOf(e(selected, -30.0), e(alternate, 90.0)))
        assertEquals(alternate, A.decide8136(nativeLoses) { true }.chosenSetup)
        assertEquals(selected, A.bestSetup8153(pays.copy(firedSetups8528 = setOf(selected)))?.id)
        val c = candidate(90.0, 1.0)
        val blocked = c.copy(setups = listOf(e(selected, -30.0), e(alternate, 90.0)))
        assertEquals("SETUP_RECORD_LOSING_8136", A.decide8136(blocked) { true }.reason)
        assertEquals("SAFETY_REFUSED_8136", A.decide8136(c.copy(safetyRefusal = "FREEZE_AUTHORITY")) { false }.reason)
        assertEquals(A.Terminal8136.DEFER_DATA,
            A.decide8136(c.copy(missingInputs = listOf("PRICE:UNKNOWN"))) { false }.terminal)
    }

    @Test fun missingCriticalQuoteDefersRatherThanRefusingOnProvisionalEconomics() {
        val thin = candidate(90.0, 1.0).copy(expectedGrossPct = 1.0)
        val incomplete = thin.copy(missingInputs = listOf("QUOTE:UNKNOWN", "OPTIONAL_SHAPE"))
        val d = A.decide8136(incomplete) { false }
        assertFalse(d.admitted)
        assertEquals(A.Terminal8136.DEFER_DATA, d.terminal)
        assertEquals("DATA_INCOMPLETE_DEFER_8136", d.reason)
        assertTrue(d.trace.contains("missing=QUOTE:UNKNOWN"))
        assertEquals("EXECUTION_ECONOMICS_8136", A.decide8136(thin) { false }.reason)
        assertEquals("SAFETY_REFUSED_8136",
            A.decide8136(incomplete.copy(safetyRefusal = "FREEZE_AUTHORITY")) { false }.reason)
    }

    @Test fun twoViableSetupsDoNotSwitchWhenOnlyTheirPooledRankingSwaps() {
        val original = candidate(20.0, 20.0)
        val swapped = original.copy(setups = listOf(e(selected, 20.0), e(alternate, 25.0)))
        for (c in listOf(original, swapped)) {
            val result = A.decide8136(c) { false }
            assertTrue(result.trace.toString(), result.admitted)
            assertEquals(selected, result.chosenSetup)
            assertEquals(9.0, result.expectedNetPct, 0.0)
        }
    }

    @Test fun paperRankingAndExistingBadQuoteMarginAreUnchanged() {
        val c = candidate(90.0, 1.0)
        assertEquals(alternate, A.bestSetup8153(c.copy(live = false))?.id)
        val invalidCurrent = c.copy(expectedGrossPct = 1.0)
        assertEquals("EXECUTION_ECONOMICS_8136", A.decide8136(invalidCurrent) { false }.reason)
    }
}
