package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PositionExcursion8082 as X
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9397 — every live sell row shows what its hold reached: peak, low, when, and how far the exit sat under the peak. */
class Aate9397EverySellCarriesItsHoldTest {
    @Test fun theColumns() {
        // OPSEC 11 Dec: the lock named peak +16 and sold at -7.8 % gross
        val ex = X.Excursion(16.0, -8.0, 1_000_000L + 120_000L, 1_000_000L + 3_400_000L, 412, "VERIFIED_EXIT_ECONOMIC")
        assertEquals(listOf("16.0", "120", "-8.0", "3400", "412", "VERIFIED_EXIT_ECONOMIC", "23.8"), X.holdColumns9397(ex, 1_000_000L, -7.8))
        assertEquals("an unobserved hold is blank", List(X.HOLD_COLUMNS_9397.size) { "" }, X.holdColumns9397(null, 1L, 1.0))
        assertEquals(X.HOLD_COLUMNS_9397.size, X.holdColumns9397(ex, 0L, Double.NaN).size)
    }

    @Test fun theWiring() {
        val j = File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        assertTrue(j.contains("finalizedPositionNet9295(e))).plus(hold9397(e)).joinToString(\",\")"))
        assertTrue(j.contains("\"Finalized Whole Position Net (SOL)\")).plus(com.lifecyclebot.engine.truth.PositionExcursion8082.HOLD_COLUMNS_9397)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionExcursion8082.kt").readText()
            .contains("book[positionId]?.let { archive9397(positionId, it) }"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9397."))
    }
}
