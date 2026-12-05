package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexCombiner9122
import com.lifecyclebot.engine.truth.ScoreLedger9121
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9122 — the rebuilt Cortex: each recorded scorer weighted by its measured rank; a backwards scorer gets no say. */
class Aate9122CortexCombinerTest {
    private val c = CortexCombiner9122

    @Test fun aScorerIsWeightedByItsMeasuredRankAndSilencedWhenInverted() {
        assertEquals("the prior stands until graded", 0.10, c.weight9122("v3", null, 0), 1e-9)
        assertEquals("measurement replaces the prior as it accrues", (60 * 0.10 + 540 * 0.30) / 600.0, c.weight9122("v3", 0.30, 540), 1e-9)
        assertEquals("a scorer ranking backwards gets no say", 0.0, c.weight9122("v3", -0.30, 540), 0.0)
        assertEquals(0.0, c.weight9122("u.momentum", -0.2, 300), 0.0)
        assertTrue("a market feature may carry either sign", c.weight9122("runup", -0.2, 300) < 0.0)
        assertEquals("an ungraded scorer with no prior is silent", 0.0, c.weight9122("u.unknown", null, 0), 0.0)
    }

    @Test fun theReadIsTheWeightedPercentile() {
        val sorted = DoubleArray(100) { it.toDouble() }
        assertEquals(0.9, c.percentile9122(sorted, 90.0), 1e-9)
        assertEquals(0.5, c.percentile9122(DoubleArray(5), 1.0), 0.0)
        assertEquals(0.8, c.combine9122(listOf(0.1 to 0.9, 0.3 to 0.9))!!, 1e-9)
        assertEquals("a negative weight turns a high percentile against the coin", -0.8, c.combine9122(listOf(-0.2 to 0.9))!!, 1e-9)
        assertNull(c.combine9122(emptyList()))
    }

    @Test fun itRanksACoinAgainstWhatItHasSeenAndIsGradedOnTheSameRecord() {
        ScoreLedger9121.resetForTest9121(); c.resetForTest9122()
        try {
            for (i in 0 until 50) c.score9122(JSONObject().put("lane","CORE").put("assetId","coin$i").put("liq", i * 1_000.0).put("v3", i.toDouble()), 1_000L)
            val high = c.score9122(JSONObject().put("lane","CORE").put("assetId","high").put("liq", 60_000.0).put("v3", 60.0), 200_000L)!!
            val low = c.score9122(JSONObject().put("lane","CORE").put("assetId","low").put("liq", 100.0).put("v3", 1.0), 400_000L)!!
            assertTrue("deep, well-scored coins read above shallow, poorly scored ones", high > 0.5 && low < -0.5)
            assertFalse("no say until its own record proves it", c.proven9122("CORE"))
            assertTrue(ScoreLedger9121.features9121(JSONObject().put("cortex9122", 0.4)).containsKey("cortex9122"))
            assertTrue(c.statusLine9122().contains("distinct mints"))
        } finally { ScoreLedger9121.resetForTest9121(); c.resetForTest9122() }
    }

    @Test fun wired() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        assertTrue(src("engine/truth/ResearchRows8877.kt").contains("CortexCombiner9122.score9122(o)?.let { o.put(\"cortex9122\", it) }"))
        assertTrue(src("engine/TradePath9074.kt").contains("CortexCombiner9122.statusLine9122()"))
    }
}
