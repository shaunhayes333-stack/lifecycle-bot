package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9404 — the tapes earn their allowance from when the day's count began, not from local midnight. */
class Aate9404TapesPacedFromCountStartTest {
    @Test fun theWindow() {
        // 03:43 local, 8.6 min after the owner's restart: 0.155 of the day vs 0.006 since the count began
        val f = B.windowFraction9404(0.155, 516_000L)
        assertEquals(516_000.0 / 86_400_000.0, f, 1e-12)
        assertTrue("a count begun at midnight paces as before", B.windowFraction9404(0.155, 13_392_000L + 600_000L) == 0.155)
        assertEquals("an unknown start earns nothing yet", 0.0, B.windowFraction9404(0.5, 0L), 0.0)
        assertEquals("clock skew is not credit", 0.0, B.windowFraction9404(0.5, -5_000L), 0.0)
        // the allowance 8.6 min in: 150 MB + 4 GB x 0.006 = ~174 MB (was 771 MB)
        assertEquals(173L, B.pace9369(f, budget = 4_000_000_000L) / 1_000_000L)
        // V5.0.9454 — the owner's 10 GB cap: 150 MB + 10 GB x 0.006 = ~210 MB
        assertEquals(209L, B.pace9369(f) / 1_000_000L)
    }

    @Test fun theWiring() {
        val d = File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText()
        assertTrue(d.contains("pace9369(windowFraction9404(dayFraction(nowMs), if (firstSampleMs9389 > 0L) nowMs - firstSampleMs9389 else 0L))"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9404."))
    }
}
