package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9416 — a pick's live fill is timed from the pick; noBirth counted by coin; the first tracked print's age bucketed. */
class Aate9416HunterClockTest {
    @Test fun theBuckets() {
        assertEquals(0, RunnerHunter9230.ageBucket9416(9_999L))
        assertEquals(1, RunnerHunter9230.ageBucket9416(10_000L))
        assertEquals(3, RunnerHunter9230.ageBucket9416(299_999L))
        assertEquals(4, RunnerHunter9230.ageBucket9416(300_000L))
    }

    @Test fun aPickIsTimedToItsFill() {
        RunnerHunter9230.pickForTest9230("Mint9416", RunnerHunter9230.Pick9230(1_000_000L, 1e-5, 20.0, 0, 40.0))
        RunnerHunter9230.filled9416("Mint9416", 1_018_000L)
        RunnerHunter9230.filled9416("NotAPick9416", 1_018_000L)
        val l = RunnerHunter9230.line9416()
        assertTrue(l, l.contains("pickToFill9416{n=1 p50=18s"))
        assertTrue(l, l.contains("in20s=1"))
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/HeardClock9075.kt").readText().contains("RunnerHunter9230.filled9416(m, atMs)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9416."))
    }
}
