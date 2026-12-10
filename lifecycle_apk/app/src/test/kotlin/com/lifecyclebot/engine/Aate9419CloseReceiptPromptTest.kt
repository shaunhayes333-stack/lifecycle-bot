package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.Cortex7885
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9419 — a close batch waits 9407's 5 minutes only while the heap floor is high; periodic snapshots keep the floor. */
class Aate9419CloseReceiptPromptTest {
    @Test fun theFloor() {
        assertEquals(0L, Cortex7885.closeGapFloorFor9419(null))
        assertEquals(0L, Cortex7885.closeGapFloorFor9419(0.49))
        assertEquals(300_000L, Cortex7885.closeGapFloorFor9419(0.50))
        val c = File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue(c.contains("maxOf(wholeGraphGapMs9218(0L, heapFloorFrac9218()), WRITE_GAP_MIN_MS_9407)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9419."))
    }
}
