package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9389 — the tapes ration against the day's pace less the rest of the day's measured other traffic. */
class Aate9389TapesLeaveTheDayItsShareTest {
    @Test fun theReserveIsTheHoursLeftAtTheMeasuredRatePlusAFloor() {
        // 23:29 local (0.9785 of the day): 0.516 h left at 250 MB/h -> 129 MB + 150 MB
        assertTrue(kotlin.math.abs(150_000_000L + (0.516 * 250_000_000.0).toLong() - B.reserve9389(1.0 - 0.516 / 24.0, 250_000_000.0)) <= 2_000L)
        assertEquals(150_000_000L, B.reserve9389(1.0, 999_000_000.0))
        assertEquals(150_000_000L + 24L * 100_000_000L, B.reserve9389(0.0, 100_000_000.0))
    }

    @Test fun theRateIsMeasuredTapeOffThenTheDayAverageThenTheCapsEvenSpread() {
        assertEquals(300_000_000.0, B.rate9389(50_000_000L, 10L * 60_000L, 0L, 0L), 1.0)
        assertEquals(1_000_000_000.0, B.rate9389(0L, 0L, 500_000_000L, 30L * 60_000L), 1.0)
        assertEquals(B.DAY_BUDGET_BYTES_9369 / 24.0, B.rate9389(0L, 0L, 0L, 60_000L), 1.0)
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText()
        assertTrue(s.contains("val next = programNext9370(programOn9370, usedToday9369(nowMs), tapePace9389(nowMs))"))
        assertTrue(s.contains("usedToday9369(nowMs) < tapePace9389(nowMs) * 3 / 4   // V5.0.9389"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9389."))
    }
}
