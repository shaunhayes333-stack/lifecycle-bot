package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchRows8877
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9415 — a research row that ends exactly at its own peak with no low seen is UNKNOWN to every pocket, never a win. */
class Aate9415OwnHighIsNotEvidenceTest {
    @Test fun theRows() {
        val frozen = JSONObject().put("net", 143.0).put("gross", 146.5).put("peakPct", 146.5).put("minPct", 0.0)
        // superseded by V5.0.9461 — a runner's frozen row is graded at the target exit's trail line from its own high (was NaN)
        assertEquals("ends at its own high: the trail line", (2.465 * 0.85 - 1.0) * 100.0 - 3.5, ResearchRows8877.rowNet8983(frozen), 1e-9)
        val frozenUnderArm = JSONObject().put("net", 17.0).put("gross", 20.0).put("peakPct", 20.0).put("minPct", 0.0)
        assertTrue("under the target exit's arm: still unknown", ResearchRows8877.rowNet8983(frozenUnderArm).isNaN())
        val sawALow = JSONObject().put("net", 143.0).put("gross", 146.5).put("peakPct", 146.5).put("minPct", -12.0)
        assertEquals(143.0, ResearchRows8877.rowNet8983(sawALow), 1e-9)
        val belowPeak = JSONObject().put("net", 40.0).put("gross", 43.0).put("peakPct", 146.5).put("minPct", 0.0)
        assertEquals(40.0, ResearchRows8877.rowNet8983(belowPeak), 1e-9)
        val small = JSONObject().put("net", 5.0).put("gross", 8.0).put("peakPct", 8.0).put("minPct", 0.0)
        assertEquals("a peak under +10 % is not the pattern", 5.0, ResearchRows8877.rowNet8983(small), 1e-9)
        assertEquals(7.0, ResearchRows8877.rowNet8983(JSONObject().put("net", 7.0)), 1e-9)
        assertTrue(ResearchRows8877.unpricedLine8992().contains("endsAtOwnHigh9415="))
    }

    @Test fun theRecord() {
        assertTrue(File("../../research/backtests_9412/bt_pocket_frozen.py").exists())
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9415."))
    }
}
