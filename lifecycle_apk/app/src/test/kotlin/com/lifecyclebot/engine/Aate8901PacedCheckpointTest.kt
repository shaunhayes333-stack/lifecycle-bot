package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.8901 — the playbook checkpoint saved back to back, once per forward outcome (02:09 CPU sample: 4.9 s of 30 s on its
 * thread). A save now starts at most once per pace; a shutdown flush does not wait; each save drains a pace of deliveries.
 */
class Aate8901PacedCheckpointTest {
    // superseded by V5.0.8966 (x4 / 10 s / 320): a save waits 19x its cost, a heavy save (100 ms+) at least 30 s, at most 60 s.
    @Test fun theNextSaveWaitsItsPaceAndAFlushNever() {
        val cap = LanePlaybook7907.CHECKPOINT_PACE_MS_8901
        assertEquals(60_000L, cap)
        assertEquals(19L, LanePlaybook7907.COST_MULT_8901)
        assertEquals("first save never waits", 0L, LanePlaybook7907.checkpointWaitMs8901(0L, 500L, 5_000L, false))
        assertEquals("a cheap save (a unit test's) waits only its cost x19", 95L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 5L, 100_000L, false))
        // superseded by V5.0.9182 — a save past its 60 s pace keeps its 19x pace up to 10 min; was "capped", cap, (9_000L -> cap)
        assertTrue("within the 60 s pace up to a 3.15 s save", LanePlaybook7907.checkpointWaitMs8901(100_000L, 3_157L, 100_000L, false) <= cap)
        assertEquals("a 9 s save waits its 19x", 171_000L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 9_000L, 100_000L, false))
        assertEquals("a shutdown flush skips the pace", 0L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 9_000L, 100_001L, true))
        assertEquals("clock moved back", 0L, LanePlaybook7907.checkpointWaitMs8901(100_000L, 400L, 99_000L, false))
        assertEquals("the longest pace of the producer's 32-per-pass", 1_920, LanePlaybook7907.SAVE_BATCH_8901)
    }

    @Test fun theWorkerWaitsAndTheFlushIsUrgent() {
        val p = File("src/main/kotlin/com/lifecyclebot/engine/cortex/LanePlaybook7907.kt").readText()
        val loop = p.substringAfter("while (checkpointRequested8372.getAndSet(false)) {").substringBefore("} finally {")
        assertTrue(loop.indexOf("awaitCheckpointPace8901()") in 0 until loop.indexOf("try { saveCheckpoint8871() }"))
        assertTrue(p.substringAfter("fun persistNow7930() {").substringBefore("persist()").contains("checkpointUrgent8901 = true"))
        assertTrue(p.contains(".take(SAVE_BATCH_8901) else emptyList()"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText().contains("LanePlaybook7907.checkpointLine8901()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 90. Audit of 20-21 Nov, and the playbook save paced (8901)"))
    }
}
