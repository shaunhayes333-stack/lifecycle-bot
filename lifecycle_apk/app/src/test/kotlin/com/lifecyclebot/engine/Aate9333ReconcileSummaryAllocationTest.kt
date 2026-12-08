package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FinalizedLearningReconciler7423.Missing
import com.lifecyclebot.engine.truth.FinalizedLearningReconciler7423.Reason
import com.lifecyclebot.engine.truth.FinalizedLearningReconciler7423.Snapshot
import org.junit.Assert.*
import org.junit.Test

class Aate9333ReconcileSummaryAllocationTest {
    @Test fun everyReasonKeepsItsOriginalSummaryClassification() {
        val expected = mapOf(
            Reason.ECONOMICS_QUARANTINED to 1, Reason.LEGACY_REPLAY to 1,
            Reason.DUPLICATE to 1, Reason.CORRUPT_ENTRY to 1,
            Reason.DURABLE_TERMINAL_UNREPAIRABLE to 1,
            Reason.BUS_PUBLISH_FAILED to 0, Reason.HISTORICAL_NO_DURABLE_FINALITY to 0,
            Reason.UNKNOWN to 0,
        )
        assertEquals(Reason.values().toSet(), expected.keys)
        expected.forEach { (reason, excluded) ->
            val row = Missing("position", reason, "full retained detail")
            val snapshot = Snapshot(1, 0, listOf(row))
            assertEquals(reason.name, excluded, snapshot.explicitExcluded)
            assertEquals(if (reason == Reason.UNKNOWN) 1 else 0, snapshot.unexplained)
            assertSame(row, snapshot.missing.single())
        }
    }

    @Test fun completeRepeatedHistoryRemainsAvailableWithExactCounts() {
        val reasons = Reason.values()
        val rows = List(16_000) { i -> Missing("position-$i", reasons[i % reasons.size], "detail-$i") }
        val snapshot = Snapshot(20_000, 4_000, rows)
        assertEquals(10_000, snapshot.explicitExcluded)
        assertEquals(2_000, snapshot.unexplained)
        assertEquals(20_000, snapshot.canonicalClosed)
        assertEquals(4_000, snapshot.finalizedPublished)
        assertSame(rows, snapshot.missing)
        assertEquals("detail-15999", snapshot.missing.last().detail)
        repeat(20) { assertEquals(10_000, snapshot.explicitExcluded) }
    }

    @Test fun summaryStillReflectsCallerOwnedListChanges() {
        val rows = mutableListOf<Missing>()
        val snapshot = Snapshot(0, 0, rows)
        assertEquals(0, snapshot.explicitExcluded)
        rows += Missing("one", Reason.CORRUPT_ENTRY, "retained")
        assertEquals(1, snapshot.explicitExcluded)
        rows += Missing("two", Reason.BUS_PUBLISH_FAILED, "repairable")
        assertEquals(1, snapshot.explicitExcluded)
        rows.clear()
        assertEquals(0, snapshot.explicitExcluded)
        assertEquals(0, snapshot.unexplained)
    }
}
