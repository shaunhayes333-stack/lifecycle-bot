package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9421 — a sell's simulation answers within its budget or reads as unavailable (the quoted routes sell), never minutes later. */
class Aate9421SellSimBoundedTest {
    @Test fun theClock() {
        assertNull("a clean simulation", CostMeter8151.simulateBounded9421(1_000L) { null })
        assertEquals("custom program error: 0x1772", CostMeter8151.simulateBounded9421(1_000L) { "custom program error: 0x1772" })
        val t0 = System.currentTimeMillis()
        assertEquals(CostMeter8151.SIM_TIMED_OUT_9421, CostMeter8151.simulateBounded9421(200L) { Thread.sleep(5_000L); null })
        assertTrue("answered on its budget", System.currentTimeMillis() - t0 < 2_000L)
        assertTrue(CostMeter8151.simTimedOutLine9421().contains("timedOut="))
    }

    @Test fun theWiring() {
        val e = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // V5.0.9730: PumpPortal's own sell build is simulated under the same budget (was: the two local builds only)
        assertEquals(3, Regex("CostMeter8151\\.simulateBounded9421\\(CostMeter8151\\.SELL_SIM_BUDGET_MS_9421\\)").findAll(e).count())
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9421."))
    }
}
