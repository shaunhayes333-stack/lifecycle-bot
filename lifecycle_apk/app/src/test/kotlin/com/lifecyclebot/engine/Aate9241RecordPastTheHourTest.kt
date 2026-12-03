package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchHour8628
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9241 — owner, 4 Dec 02:15: "the record has to go past an hour". Each exported launch also carries TAIL_9241: its
 * witnessed prints from birth + 1 h to birth + 24 h (or now) in 1-minute bars.
 */
class Aate9241RecordPastTheHourTest {
    @Test fun theTailUsesTheSameFoldAtOneMinute() {
        val bars = java.util.TreeMap<Long, DoubleArray>()
        LaunchHour8628.bars8741(bars, 3_600_500L, 1.0, true, 0.5, 60_000L)
        LaunchHour8628.bars8741(bars, 3_650_000L, 3.0, true, 1.0, 60_000L)
        LaunchHour8628.bars8741(bars, 3_660_000L, 2.0, false, 0.2, 60_000L)
        assertEquals(listOf(60L, 61L), bars.keys.toList())
        assertEquals(3.0, bars[60L]!![1], 1e-12)
        assertEquals(1.0, bars[61L]!![5], 1e-12)
        assertEquals(24L * 3_600_000L, LaunchHour8628.TAIL_MS_9241)
    }

    @Test fun theExportWritesIt() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchHour8628.kt").readText()
        assertTrue(s.contains("tailRow9241(db, mint, born, end, minOf(now, born + TAIL_MS_9241), limits[1])"))
        assertTrue(s.contains("put(\"kind\", \"TAIL_9241\")"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 346. The record goes past the hour (9241)"))
    }
}
