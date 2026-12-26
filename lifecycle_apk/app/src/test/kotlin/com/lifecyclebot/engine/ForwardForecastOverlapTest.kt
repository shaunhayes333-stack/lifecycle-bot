package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PaperSeededPrior6991
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Each detail cell is a subset of the same lane, band and regime parent. */
class ForwardForecastOverlapTest {
    private lateinit var saved: String
    @org.junit.Before fun saveState() { saved = ForwardOutcomeModel.exportState() }
    @org.junit.After fun restoreState() {
        ForwardOutcomeModel.reset()
        ForwardOutcomeModel.importState(saved)
    }

    private fun load(lane: String, detail: Int, parent: Int, mode: String, mean: Double = -4.0) {
        fun cell(n: Int) = JSONObject().put("n", n).put("mean", mean).put("m2", 0.0)
            .put("w", if (mean > 0) n else 0).put("r", 0)
        val prefix = "$mode|$lane|S80"
        ForwardOutcomeModel.importState(JSONObject()
            .put("fine", JSONObject().put("$prefix|A|NORMAL|EARLY", cell(detail)))
            .put("coarse", JSONObject().put("$prefix|NORMAL", cell(parent))).toString())
    }

    private fun read(lane: String, paper: Boolean = false) =
        ForwardOutcomeModel.forecast(lane, 85, "A", "NORMAL", "EARLY", paper)

    @Test fun aNeutralFallbackUsesNoCellAndCannotCrossTheTenObservationWeightBoundary() {
        for (paper in listOf(false, true)) for (parent in 0..9) for (detail in 0..parent) {
            val lane = "SPARSE" + (if (paper) "P" else "L") + parent + "_" + detail
            load(lane, detail, parent, if (paper) "P" else "L")
            val f = read(lane, paper)
            assertEquals("bootstrap", f.source)
            assertEquals(lane, 0L, f.samples)
            assertEquals(0.5, f.pWin, 0.0)
            assertEquals(1.0, f.convictionNudge, 0.0)
            assertFalse(ForwardOutcomeModel.hasTerminalEvidence7838(f))
        }
    }

    @Test fun matureFineAndParentCellsStillHaveTheirOwnCountAndDirection() {
        load("MATUREA", 9, 10, "L")
        load("MATUREB", 10, 13, "L", 17.0)
        val a = read("MATUREA")
        val b = read("MATUREB")
        assertEquals("coarse", a.source)
        assertEquals("fine", b.source)
        assertEquals(10L, a.samples)
        assertEquals(10L, b.samples)
        assertEquals(-4.0, a.expectedPnl, 0.0)
        assertEquals(17.0, b.expectedPnl, 0.0)
        assertTrue(a.convictionNudge < 1.0 && b.convictionNudge > 1.0)
    }

    @Test fun paperLabelsFadeAgainstTheParentOnceAndRemainUnavailableToLive() {
        load("LABELPAIR", 5, 8, "P")
        load("LABELPAIR", 13, 17, "S8527", 12.0)
        val p = read("LABELPAIR", true)
        assertEquals("fine_label_prior_assessed6991", p.source)
        assertEquals(PaperSeededPrior6991.shrinkOptimism(12.0, 0.0, 8L), p.expectedPnl, 1e-10)
        assertEquals(13L, p.samples)
        assertFalse(ForwardOutcomeModel.hasTerminalEvidence7838(p))
        assertEquals("bootstrap", read("LABELPAIR").source)
        assertEquals(0L, read("LABELPAIR").samples)
    }
}
