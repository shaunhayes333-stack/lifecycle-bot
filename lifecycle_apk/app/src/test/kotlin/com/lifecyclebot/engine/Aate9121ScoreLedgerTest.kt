package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ScoreLedger9121
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9121 — every unified component, V4 and Cortex number rides the decision record and is graded at every horizon. */
class Aate9121ScoreLedgerTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aScorerThatRanksWinnersHasAPositiveIcAndAnInvertedOneANegative() {
        ScoreLedger9121.resetForTest9121()
        try {
            ScoreLedger9121.note9121("M", mapOf("momentum" to 12.0))
            assertEquals(12.0, ScoreLedger9121.snapshot9121("M")!!.getDouble("u.momentum"), 0.0)
            for (i in 0 until 100) {
                val p = JSONObject().put("v3", i.toDouble()).put("sc9121", JSONObject().put("u.good", i.toDouble()).put("u.bad", -i.toDouble()))
                ScoreLedger9121.observe9121(p.toString(), 14_400_000L, i - 50.0)
            }
            assertEquals(1.0, ScoreLedger9121.icOf9121("u.good", 14_400_000L)!!, 1e-9)
            assertEquals(-1.0, ScoreLedger9121.icOf9121("u.bad", 14_400_000L)!!, 1e-9)
            assertEquals(1.0, ScoreLedger9121.icOf9121("v3", 14_400_000L)!!, 1e-9)
            assertNull("another horizon is graded on its own", ScoreLedger9121.icOf9121("u.good", 86_400_000L))
            val s = ScoreLedger9121.skills9121().first { it.feature == "u.good" }
            assertEquals(39.5, s.topNet, 1e-9); assertEquals(-40.5, s.botNet, 1e-9)   // top fifth i=80..99 -> +30..+49; bottom i=0..19 -> -50..-31
            assertTrue(ScoreLedger9121.statusLine9121().contains("240m best[") && ScoreLedger9121.statusLine9121().contains("inverted="))
        } finally { ScoreLedger9121.resetForTest9121() }
    }

    @Test fun wired() {
        assertTrue(src("v3/scoring/MetaCognitionAI.kt").contains("ScoreLedger9121.note9121(mint, components.associate { it.name to it.value.toDouble() })"))
        assertTrue(src("engine/truth/ResearchRows8877.kt").contains("o.put(\"sc9121\", sc)"))
        assertTrue(src("engine/truth/ResearchFollow8884.kt").contains("ScoreLedger9121.observe9121(w.precursor9049, horizon, r.first)"))
        assertTrue(src("engine/TradePath9074.kt").contains("ScoreLedger9121.statusLine9121()"))
    }
}
