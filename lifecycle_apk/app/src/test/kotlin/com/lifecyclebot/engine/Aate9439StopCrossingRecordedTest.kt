package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerTargetPath9049
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9439 — each coin's path records the observed stop crossing: the crossing mark, the mark before it and the gap. */
class Aate9439StopCrossingRecordedTest {
    @Test fun theCrossingIsRecorded() {
        val p = RunnerTargetPath9049.start(1_000L, 1_000L, 12.0, 3.0) ?: return
        p.observe(2_000L, -5.0)
        p.observe(251_000L, -30.0)
        p.observe(260_000L, -40.0)
        val j = p.json()
        assertTrue(j, j.contains("\"stopGrossPct9439\":-30.000"))
        assertTrue(j, j.contains("\"stopPrevGrossPct9439\":-5.000"))
        assertTrue(j, j.contains("\"stopGapMs9439\":249000"))
        val q = RunnerTargetPath9049.start(1_000L, 1_000L, 12.0, 3.0) ?: return
        q.observe(2_000L, 4.0)
        assertTrue(q.json().contains("\"stopGrossPct9439\":null"))
    }
}
