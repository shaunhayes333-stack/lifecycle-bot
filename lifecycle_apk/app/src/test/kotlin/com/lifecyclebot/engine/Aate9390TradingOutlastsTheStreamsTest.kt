package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9390 — from 3 GB only held positions stream and trading reads go on; from 6 GB only execution. */
class Aate9390TradingOutlastsTheStreamsTest {
    @Test fun theBands() {
        assertEquals(0, B.band9390(2_999_999_999L))
        assertEquals(1, B.band9390(3_000_000_000L))
        assertEquals("the 4 GB day no longer stops trading reads", 1, B.band9390(4_013_000_000L))
        assertEquals(2, B.band9390(6_000_000_000L))
        assertTrue(B.STREAMS_STOP_BYTES_9390 < B.DAY_BUDGET_BYTES_9369 && B.DAY_BUDGET_BYTES_9369 < B.TRADING_CEILING_BYTES_9390)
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
