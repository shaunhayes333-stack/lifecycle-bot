package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9427 — a failed cull sell is asked again in 15 s; the no-new-high clock is no longer reset before the sell lands (51zsXE3N: +34 s -> +536 s). */
class Aate9427FailedCullAskedAgainTest {
    @Test fun theReaskGap() {
        assertEquals(15_000L, Executor.CULL_REASK_MS_9427)
        assertTrue(Executor.cullReaskDue9427(null, 1_000L))
        assertFalse(Executor.cullReaskDue9427(1_000L, 15_999L))
        assertTrue(Executor.cullReaskDue9427(1_000L, 16_000L))
        assertTrue("a clock that ran backwards never blocks", Executor.cullReaskDue9427(20_000L, 1_000L))
    }

    @Test fun theClockIsKept() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertFalse(s.contains("lastNewHighMs7388.remove(\"\${ts.mint}|\${p7388.entryTime}\")"))
        assertFalse(s.contains("lastNewHighMs7388.remove(\"\${ts.mint}|\${p.entryTime}\")"))
        assertTrue(s.indexOf("noteCullAsked9427(\"\${ts.mint}|\${p7388.entryTime}\", now7388)") in 1 until s.indexOf("requestSell(ts = ts, reason = \"DEAD_MONEY_CULL_7388\""))
        assertTrue(s.contains("if (!cullReaskDue9427(cullAskedMs9427[\"\${ts.mint}|\${p7388.entryTime}\"], now7388)) return@run"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9427."))
    }
}
