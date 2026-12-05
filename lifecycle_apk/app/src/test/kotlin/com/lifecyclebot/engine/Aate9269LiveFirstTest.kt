package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9269 — work that decides no live trade runs at full cadence only while the heap has room. */
class Aate9269LiveFirstTest {
    @Test fun theGapFollowsMemoryPressure() {
        assertEquals(0L, LiveFirst9269.gapMs9269("NORMAL", 5_000L))
        assertEquals("SOFT: once per six periods", 30_000L, LiveFirst9269.gapMs9269("SOFT", 5_000L))
        assertEquals(60_000L, LiveFirst9269.gapMs9269("SOFT", 10_000L))
        assertEquals("HARD: never starved, once per 5 min", 300_000L, LiveFirst9269.gapMs9269("HARD", 5_000L))
        assertEquals(300_000L, LiveFirst9269.gapMs9269("CRITICAL", 10_000L))
    }

    @Test fun churnCanBeHighOnAHeapWithSpaceAndCanRecover() {
        val p = LiveFirst9269.BlockingGcPressure()
        assertEquals("NORMAL", p.read(1_000L) { 10L })
        assertEquals("NORMAL", p.read(8_000L) { error("sample interval") })
        assertEquals("HARD", p.read(16_000L) { 10_510L })
        assertEquals("SOFT", p.read(31_000L) { 13_510L })
        assertEquals("NORMAL", p.read(46_000L) { 13_600L })
        assertEquals("NORMAL", p.read(61_000L) { -1L })
        assertEquals("NORMAL", p.read(76_000L) { 20_000L })
    }

    @Test fun wired() {
        val src = { p: String -> File("src/main/kotlin/com/lifecyclebot/$p").readText() }
        assertTrue(src("engine/BotService.kt").contains("if (cfg.paperMode || LiveFirst9269.mayRun9269(\"SHADOW_EVIDENCE_8372\", 5_000L)) dispatchShadowEvidenceTicks8372(tokenStatesCopy)"))
        assertTrue(src("engine/truth/VaultFollow9076.kt").contains("LiveFirst9269.mayRun9269(\"VAULT_FOLLOW_9076\", TICK_MS_9076)"))
        assertTrue(src("engine/TradePath9074.kt").contains("LiveFirst9269.statusLine9269()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 375. Live first: non-trading work yields to the heap (9269)"))
    }
}
