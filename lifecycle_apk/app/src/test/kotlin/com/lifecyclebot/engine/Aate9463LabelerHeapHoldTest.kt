package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9463 — in LIVE under memory pressure the labeler admits new observations under half its cap. */
class Aate9463LabelerHeapHoldTest {
    @Test fun half_room_only_in_live_under_pressure() {
        val cap = ForwardCheckpoint8401.MAX_PENDING_ROWS_9313
        assertEquals(cap, ForwardReturnLabeler7731.pendingCapPure9463(true, "NORMAL"))
        assertEquals(cap / 2, ForwardReturnLabeler7731.pendingCapPure9463(true, "SOFT"))
        assertEquals(cap / 2, ForwardReturnLabeler7731.pendingCapPure9463(true, "HARD"))
        assertEquals("paper keeps its room", cap, ForwardReturnLabeler7731.pendingCapPure9463(false, "HARD"))
        assertTrue(ForwardReturnLabeler7731.heapHoldLine9463().startsWith("labelerHeapHold9463{newObservationsHeld="))
    }

    @Test fun recorded() {
        assertTrue(File("../../docs/forensics/9463-heap-map-0046.md").readText().contains("ForwardReturnLabeler7731.pending"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9463."))
    }
}
