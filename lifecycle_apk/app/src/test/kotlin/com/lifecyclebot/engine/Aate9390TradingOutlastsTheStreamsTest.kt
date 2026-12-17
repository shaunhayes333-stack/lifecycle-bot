package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9390 — from 3 GB only held positions stream and trading reads go on; from 6 GB only execution. */
class Aate9390TradingOutlastsTheStreamsTest {
    @Test fun theBands() {
        // V5.0.9454 — owner's 10 GB cap (12 Dec 21:11): streams stop at 7.5 GB; band 2 from the cap itself (V5.0.9597: trading reads go on there, background waits)
        assertEquals(0, B.band9390(7_499_999_999L))
        assertEquals("the old 4 GB and 6 GB marks no longer stop anything", 0, B.band9390(6_000_000_000L))
        assertEquals(1, B.band9390(7_500_000_000L))
        assertEquals(1, B.band9390(9_999_999_999L))
        assertEquals(2, B.band9390(10_000_000_000L))
        assertTrue(B.STREAMS_STOP_BYTES_9390 < B.DAY_BUDGET_BYTES_9369 && B.DAY_BUDGET_BYTES_9369 <= B.TRADING_CEILING_BYTES_9390)
    }

    @Test fun theWiring() {
        val d = File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText()
        assertTrue(d.contains("fun spent9369(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) >= TRADING_CEILING_BYTES_9390"))
        assertTrue(d.contains("DAY_BUDGET_BYTES_9369, STREAMS_STOP_BYTES_9390)"))   // V5.0.9404: paced from when the count began
        val w = File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue(w.contains("if (DataBudget9369.streamsHeld9390() && mint !in pinnedMints7807()) return"))
        assertTrue(w.contains("trimToHeldIfDue9390(System.currentTimeMillis())   // V5.0.9390"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9390."))
    }
}
