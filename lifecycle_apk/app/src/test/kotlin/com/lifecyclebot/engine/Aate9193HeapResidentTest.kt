package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9193 — closed positions' entry snapshots live on disk; expired desk-stage keys are pruned every minute. */
class Aate9193HeapResidentTest {
    @Test fun onlyClosedDurableOldEntriesLeaveMemory() {
        val now = 10_000_000_000L
        val h2 = EntryStrategySnapshot6450.RESIDENT_MS_9193
        assertTrue(EntryStrategySnapshot6450.droppable9193(true, true, now - h2, now, h2))
        assertFalse("open", EntryStrategySnapshot6450.droppable9193(false, true, now - h2, now, h2))
        assertFalse("not yet durable", EntryStrategySnapshot6450.droppable9193(true, false, now - h2, now, h2))
        assertFalse("too recent", EntryStrategySnapshot6450.droppable9193(true, true, now - h2 + 1, now, h2))
        assertFalse("entry time unknown", EntryStrategySnapshot6450.droppable9193(true, true, 0L, now, h2))
    }

    @Test fun wired() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        assertTrue(src("engine/MemoryGuard7977.kt").contains("EntryStrategySnapshot6450.trim9193(hard(p))"))
        val e = src("engine/truth/EntryStrategySnapshot6450.kt")
        assertTrue("a read from disk is durable", e.contains("durable9193.add(positionId)   // V5.0.9193"))
        assertTrue(src("engine/ToolkitSignalSheet.kt").contains("if (now - deskStagePruneAt7481.get() > 60_000L &&"))
    }
}
