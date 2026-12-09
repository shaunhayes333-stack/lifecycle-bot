package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9357 — the launch replay's half-hour gap is counted from the end of a run (one run measured at 1,127 s). */
class Aate9357ReplayGapFromTheEndTest {
    @Test fun theGapStartsWhenTheRunEnds() {
        assertEquals(2_127_000L, LaunchReplay8744.nextGapStart9357(startedMs = 1_000_000L, endedMs = 2_127_000L))
        assertEquals("a clock that went backwards never shortens the gap", 1_000_000L, LaunchReplay8744.nextGapStart9357(1_000_000L, 900_000L))
    }

    @Test fun theRunCarriesTheRule() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchReplay8744.kt").readText()
        assertTrue(s.contains("lastRunMs = nextGapStart9357(lastRunMs, System.currentTimeMillis())"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9357. The launch replay's gap runs from the end of a run"))
    }
}
