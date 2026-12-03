package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9238 — 01:35 report: fireTrace9209 slot p50 5.1 s, first pass returned p50 82.0 s (p90 132.1 s); avgCycle 9.6 s,
 * worst 87.8 s, 656 supervisor worker timeouts. Every processTokenCycle pass is split into its stages (measurement only).
 */
class Aate9238PassStagesTest {
    @Test fun aPassIsSplitIntoItsStages() {
        val p = CycleClock9238.Pass9238()
        p.mark("A"); p.mark("B")
        CycleClock9238.record9238(p, "FAST_LANE")
        assertEquals(listOf("A", "B", "TAIL_LANES_AND_GATES"), p.stages.map { it.first })
        assertEquals(42, CycleClock9238.timed9238("X") { 42 })
        assertEquals(Triple(3L, 4L, 5L), CycleClock9238.quantiles9238(longArrayOf(5, 1, 4, 2, 3)))
        val line = CycleClock9238.statusLine9238()
        assertTrue(line.contains("TOTAL_FAST_LANE{") && line.contains("A{n="))
    }

    @Test fun wired() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val i = bot.indexOf("cycleMark9238(\"ENTRY_CHECKS\")"); val j = bot.indexOf("CycleClock9238.timed9238(\"DEX_PAIR_READ\") { dex.getBestPair(mint) }")
        val k = bot.indexOf("cycleMark9238(\"PAIR_TO_V3\")"); val l = bot.indexOf("cycleMark9238(\"V3_TO_NATIVE\")")
        assertTrue(i in 1 until j && j < k && k < l)
        assertTrue(bot.contains("CycleClock9238.record9238(trace.pass9238, if (fastLanePass9238.get() == true) \"FAST_LANE\" else \"OTHER\")"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText().contains("CycleClock9238.statusLine9238()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 343. Every pass says where its seconds went (9238)"))
    }
}
