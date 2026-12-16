package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AateAuditExitHistoryBookTest {
    @Test fun mixedLegacyAndPaperCanNeverSupplyLiveHoldAndTimeExitEvidence() {
        val lane = "AUDIT_EXIT_HISTORY_BOOK"
        val reasons = listOf("TIME_EXIT")
        val modes = listOf(null, "LIVE", "PAPER")
        fun early(paper: Boolean) = OutcomeGates.earlyExitByHoldBucket(lane, 35L, 0.0, paper)
        fun extension(paper: Boolean, pnl: Double = 2.0) =
            OutcomeGates.timeExitExtensionMult(lane, "TIME_EXIT", pnl, paper)
        try {
            HoldDurationTracker.importState(mapOf("$lane:5" to List(100) { -6.0 }))
            ExitReasonTracker.importState(mapOf("$lane:TIME_EXIT" to List(25) { -6.0 }))
            assertFalse(early(false))
            assertEquals(1.0, extension(false), 0.0)
            repeat(100) { HoldDurationTracker.record(lane, 35L, -6.0, "PAPER") }
            repeat(25) { ExitReasonTracker.record(lane, "TIME_EXIT", -6.0, "PAPER") }
            assertTrue(early(true)); assertFalse(early(false))
            assertEquals(1.5, extension(true), 0.0); assertEquals(1.0, extension(false), 0.0)
            repeat(99) { HoldDurationTracker.record(lane, 35L, -6.0, "LIVE") }
            repeat(24) { ExitReasonTracker.record(lane, "TIME_EXIT", -6.0, "LIVE") }
            assertFalse(early(false)); assertEquals(1.0, extension(false), 0.0)
            HoldDurationTracker.record(lane, 35L, -6.0, "LIVE")
            ExitReasonTracker.record(lane, "TIME_EXIT", -6.0, "LIVE")
            assertTrue(early(false)); assertEquals(1.5, extension(false), 0.0)
            assertEquals(1.0, extension(false, -0.1), 0.0)
            val hold = HoldDurationTracker.exportState().filterKeys { it.startsWith(lane) }
            val exit = ExitReasonTracker.exportState().filterKeys { it.startsWith(lane) }
            assertEquals(setOf("$lane:5", "$lane@LIVE:5", "$lane@PAPER:5"), hold.keys)
            assertEquals(setOf("$lane:TIME_EXIT", "$lane@LIVE:TIME_EXIT", "$lane@PAPER:TIME_EXIT"), exit.keys)
            HoldDurationTracker.importState(hold)
            ExitReasonTracker.importState(exit)
            assertTrue(early(false)); assertEquals(1.5, extension(false), 0.0)
        } finally {
            HoldDurationTracker.importState(modes.associate { "${ExitHistoryBook9551.qualify(lane, it)}:5" to emptyList() })
            ExitReasonTracker.importState(modes.flatMap { mode ->
                reasons.map { "${ExitHistoryBook9551.qualify(lane, mode)}:$it" to emptyList<Double>() }
            }.toMap())
        }
    }
}
