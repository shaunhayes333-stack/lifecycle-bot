package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TruePathLabel9264
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AateRunnerPeakTimingTest {
    private val decision = 100_000L
    private fun data(vararg prints: Pair<Long, Double>): JSONObject =
        JSONObject("{" + TruePathLabel9264.columns9264(prints.toList(), decision).removePrefix(",") + "}")

    @Test fun aFutureRunnerAfterAStopWasNotHeld() {
        val r = data(105_000L to 1.0, 106_000L to 0.8, 107_000L to 4.0)
        assertEquals(300.0, r.getDouble("tpPeak9264"), 1e-8)
        assertEquals(0.0, r.getDouble("tpPreExitPeakPct9264"), 1e-8)
        assertEquals(300.0, r.getDouble("tpPostExitPeakPct9264"), 1e-8)
        assertEquals(107_000L, r.getLong("tpPostExitPeakMs9264"))
        assertTrue(r.getDouble("tpNet9264") < 0.0)
    }

    @Test fun aHigherPrintWhileHeldCountsEvenWhenTheNextPrintGapsBelowIt() {
        val r = data(105_000L to 1.0, 106_000L to 3.1, 107_000L to 0.8, 108_000L to 1.1)
        assertEquals(210.0, r.getDouble("tpPreExitPeakPct9264"), 1e-8)
        assertEquals(106_000L, r.getLong("tpPreExitPeakMs9264"))
        assertEquals(10.0, r.getDouble("tpPostExitPeakPct9264"), 1e-8)
        assertTrue(r.getDouble("tpNet9264") < 0.0)
    }

    @Test fun unresolvedOrEqualClockPrintsDoNotBecomeHeldHighs() {
        val a = data(105_000L to 1.0, 106_000L to 2.0)
        assertTrue(a.isNull("tpPreExitPeakPct9264") && a.isNull("tpPostExitPeakPct9264"))
        val b = data(105_000L to 1.0, 106_000L to 0.8, 106_000L to 4.0)
        assertEquals(300.0, b.getDouble("tpPeak9264"), 1e-8)
        assertTrue(b.isNull("tpPostExitPeakPct9264"))
        assertTrue(b.isNull("tpPreExitPeakPct9264") || b.getDouble("tpPreExitPeakPct9264") < 200.0)
    }
}
