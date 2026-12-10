package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9394 — the tapes are paced to the day's pace (capped at 3 GB) without the 9389 reserve; the wire meter has its own line. */
class Aate9394TapesSeeAgainTest {
    @Test fun theTapePaceHasNoReserve() {
        val d = File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText()
        assertTrue(d.contains("private fun tapePace9389(nowMs: Long): Long = minOf(pace9369(windowFraction9404(dayFraction(nowMs), if (firstSampleMs9389 > 0L) nowMs - firstSampleMs9389 else 0L)), DAY_BUDGET_BYTES_9369, STREAMS_STOP_BYTES_9390)"))
        assertFalse(d.contains("STREAMS_STOP_BYTES_9390) - reserve9389("))
    }

    @Test fun theWireMeterHasItsOwnLine() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText()
        assertTrue(t.contains("{ com.lifecyclebot.network.NetBytes9368.wireLine9394() }"))
        assertFalse(File("src/main/kotlin/com/lifecyclebot/network/NetBytes9368.kt").readText().contains("measurement only] \" +"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9394."))
    }
}
