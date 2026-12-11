package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9433 — measurement only: the native evaluation after its lanes is metered (NATIVE_REVIEW_9433, NATIVE_POST_9433). */
class Aate9433NativeSplitMeteredTest {
    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        val a = s.indexOf("AllocMeter9261.end9263(\"NATIVE_LANES_9413\", lanes9413)")
        val b = s.indexOf("val review9433 = AllocMeter9261.begin9263()")
        val c = s.indexOf("AllocMeter9261.end9263(\"NATIVE_REVIEW_9433\", review9433)")
        val d = s.indexOf("AllocMeter9261.end9263(\"NATIVE_POST_9433\", post9433)")
        assertTrue(a in 1 until b); assertTrue(b < c); assertTrue(c < d)
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9433."))
    }
}
