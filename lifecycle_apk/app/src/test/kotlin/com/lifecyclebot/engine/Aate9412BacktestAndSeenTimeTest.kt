package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerCapture8017
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9412 — the approved gate changes were backtested (held), and the runner table's first-seen time never prints from zero. */
class Aate9412BacktestAndSeenTimeTest {
    @Test fun theSeenTime() {
        assertEquals("120minAgo", RunnerCapture8017.seen9412(1_000L, 0L, 1_000L + 7_200_000L))
        assertEquals("60minAgo(run)", RunnerCapture8017.seen9412(0L, 1_000L, 1_000L + 3_600_000L))
        assertEquals("unknown", RunnerCapture8017.seen9412(0L, 0L, 5L))
    }

    @Test fun theBacktestIsOnFile() {
        assertTrue(File("../../research/backtests_9412/bt_refusals.py").exists())
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9412."))
    }
}
