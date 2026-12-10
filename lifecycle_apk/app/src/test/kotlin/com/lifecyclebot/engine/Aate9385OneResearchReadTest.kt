package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchScan9385 as S
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9385 — one read of the research seed and file serves every pocket; each line is parsed at most once. */
class Aate9385OneResearchReadTest {
    @Test fun aLineIsParsedOnceForEveryPocketThatWantsIt() {
        val seen = ArrayList<String>()
        val parsedObjects = HashSet<Int>()
        fun c(name: String, seed: Boolean, test: String) = S.Consumer(name, seed, wants = { true },
            line = { l, o, _ -> if (l.contains(test)) o()?.let { parsedObjects.add(System.identityHashCode(it)); seen.add("$name:${it.optString("lane")}") } },
            done = { })
        val cs = listOf(c("a", true, "horizonMs"), c("b", true, "lane"), c("f", false, "lane"))
        S.offer9385("{\"horizonMs\":3600000,\"lane\":\"CORE\"}", cs, seed = false)
        assertEquals(listOf("a:CORE", "b:CORE", "f:CORE"), seen)
        assertEquals("one parse shared", 1, parsedObjects.size)
        seen.clear()
        S.offer9385("{\"horizonMs\":3600000,\"lane\":\"SEED\"}", cs, seed = true)
        assertEquals("a seed line skips a file-only pocket", listOf("a:SEED", "b:SEED"), seen)
        seen.clear()
        S.offer9385("{\"x\":1}", cs, seed = false)
        assertEquals(emptyList<String>(), seen)
        JSONObject("{}")
    }

    @Test fun theWiring() {
        assertTrue("researchScan9385" in JobCost8813.GATED_9033)
        val b = File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText()
        assertTrue(b.contains("ResearchScan9385.statusLine9385()"))
        val lane = File("src/main/kotlin/com/lifecyclebot/engine/truth/LanePocket8934.kt").readText()
        assertTrue(lane.contains("io.execute { try { for (r in batch) try { file(r); SharedRunnerLab9051.restore9098(r) }"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9385."))
    }
}
