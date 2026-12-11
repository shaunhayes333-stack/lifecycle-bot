package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DenseMarks9443 as D
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9443 — a $5-20k coin is asked for a mark every 20 s in its first hour. */
class Aate9443DenseMarksTest {
    @Test fun band() {
        assertTrue(D.wants9443(8_000.0, 60_000L, 100_000L, 50_000L, 121_000L))
        assertFalse("marked 19 s ago", D.wants9443(8_000.0, 60_000L, 102_000L, 50_000L, 121_000L))
        assertFalse("under 5k", D.wants9443(4_999.0, 60_000L, 0L, 0L, 121_000L))
        assertFalse("20k and over", D.wants9443(20_000.0, 60_000L, 0L, 0L, 121_000L))
        assertFalse("past the hour", D.wants9443(8_000.0, 3_600_000L, 0L, 0L, 3_700_000L))
        assertFalse("no cap", D.wants9443(Double.NaN, 60_000L, 0L, 0L, 121_000L))
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(s.contains("if (DenseMarks9443.wants9443(o.entryMcap, age, o.lastPxAtMs, o.atMs, nowMs)) {"))
        assertTrue(s.contains("\${DenseMarks9443.statusLine()}"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9443."))
    }
}
