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
            assertEquals(12.0, ScoreLedger9121.snapshot9121("M", "CORE", System.currentTimeMillis())!!.getDouble("u.momentum"), 0.0)
            for (i in 0 until 100) {
                val p = JSONObject().put("v3", i.toDouble()).put("sc9121", JSONObject().put("u.good", i.toDouble()).put("u.bad", -i.toDouble()))
                val mint = "coin$i"
                p.put("assetId", mint).put("lane", "CORE").put("atMs", 10L).put("v", 1)
                val row = JSONObject().put("t", 10L).put("mint", mint).put("lane", "CORE").put("horizonMs", 14_400_000L)
                    .put("net", i - 50.0).put("gross", i - 47.0).put("precursor9049", p)
                repeat(2) { ScoreLedger9121.observeFiled(row) }
            }
            assertEquals(1.0, ScoreLedger9121.skill("CORE", "u.good", 14_400_000L)?.ic!!, 1e-9)
            assertEquals(-1.0, ScoreLedger9121.skill("CORE", "u.bad", 14_400_000L)?.ic!!, 1e-9)
            assertEquals(1.0, ScoreLedger9121.skill("CORE", "v3", 14_400_000L)?.ic!!, 1e-9)
            assertNull("another horizon is graded on its own", ScoreLedger9121.skill("CORE", "u.good", 86_400_000L)?.ic)
            val s = ScoreLedger9121.skill("CORE", "u.good", 14_400_000L)!!
            assertEquals(100, s.n)
            assertEquals(39.5, s.topNet, 1e-9); assertEquals(-40.5, s.botNet, 1e-9)   // top fifth i=80..99 -> +30..+49; bottom i=0..19 -> -50..-31
            assertTrue(ScoreLedger9121.statusLine9121().contains("240m laneMintPairs=100"))
        } finally { ScoreLedger9121.resetForTest9121() }
    }

    @Test fun wired() {
        assertTrue(src("v3/scoring/MetaCognitionAI.kt").contains("ScoreLedger9121.note9121(mint, components.associate { it.name to it.value.toDouble() })"))
        assertTrue(src("engine/truth/ResearchRows8877.kt").contains("o.put(\"sc9121\", sc)"))
        assertTrue(src("engine/truth/ResearchRows8877.kt").contains("ScoreLedger9121.observeFiled("))
        assertTrue(src("engine/TradePath9074.kt").contains("ScoreLedger9121.statusLine9121()"))
    }
}
