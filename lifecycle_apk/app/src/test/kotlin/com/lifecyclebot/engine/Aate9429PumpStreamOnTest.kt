package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9429 — owner 11 Dec 15:04: "we need the pump stream on". The tape stays on; its bytes are left out of the budget's count. */
class Aate9429PumpStreamOnTest {
    @Test fun theStreamIsOn() {
        assertTrue(B.PUMP_STREAM_ON_9429)
        assertEquals(1_000L, B.budgetCount9429(5_000L, 4_000L))
        assertEquals("never below zero", 0L, B.budgetCount9429(1_000L, 4_000L))
        assertEquals(5_000L, B.budgetCount9429(5_000L, -1L))
    }

    @Test fun theWiring() {
        val d = File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText()
        assertTrue(d.contains("return PUMP_STREAM_ON_9429 || next"))
        assertTrue(d.contains("= budgetCount9429(phoneToday9429(nowMs), tape9429.get())"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/HeliusCurveTape8354.kt").readText()
            .contains("DataBudget9369.noteProgramTape9429(bytes.toLong(), nowMs)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9429."))
    }
}
