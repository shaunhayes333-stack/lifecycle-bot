package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.GateOutcome8418
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** V5.0.9140 — LIVE refuses a coin the edge model forecasts to lose, even with its lane empty; paper still tries it. */
class Aate9140ForecastLossLiveTest {
    @Before fun setup() = GateOutcome8418.resetForTests8418()
    @After fun cleanup() = GateOutcome8418.resetForTests8418()

    private fun verdict(p: Double, pays: Boolean = false) =
        EdgeModel8537.Verdict(p, false, "MIND8842", 900L, 0, Double.NaN, Double.NaN, -6.5, lossPays8865 = pays)
    private val base = CandidateAdmission8136.Candidate8136("m9140", "EXPRESS", null,
        expectedGrossPct = 20.0, costPct = 4.5, genericScore = 80.0, genericFloor = 15.0)

    @Test fun gj226gvq_is_not_bought_on_a_minus_3_5_forecast() {
        val live = base.copy(live = true, recordProbe8429 = true, edge8537 = verdict(-3.5))
        assertEquals(CandidateAdmission8136.EDGE_FORECAST_LOSS_LIVE_9140, CandidateAdmission8136.edgeModelRefusal8537(live, null, mutableListOf()))
        assertTrue(CandidateAdmission8136.verifiedRecordDoor8650(CandidateAdmission8136.EDGE_FORECAST_LOSS_LIVE_9140))
        assertTrue(CandidateAdmission8136.edgeLetThrough8827().contains("liveLaneEmpty9140="))
    }

    @Test fun what_still_passes() {
        assertNull("paper tries it", CandidateAdmission8136.edgeModelRefusal8537(base.copy(recordProbe8429 = true, edge8537 = verdict(-3.5)), null, mutableListOf()))
        assertNull("the record that pays", CandidateAdmission8136.edgeModelRefusal8537(base.copy(live = true, recordProbe8429 = true, edge8537 = verdict(-3.5, pays = true)), null, mutableListOf()))
        assertNull("a forecast of zero or better", CandidateAdmission8136.edgeModelRefusal8537(base.copy(live = true, recordProbe8429 = true, edge8537 = verdict(0.4)), null, mutableListOf()))
    }
}
