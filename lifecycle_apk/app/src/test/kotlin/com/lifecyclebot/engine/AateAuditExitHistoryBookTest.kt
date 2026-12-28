package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AateAuditExitHistoryBookTest {
    /**
     * superseded by V5.0.9787 (R251) — the hold-time and exit-reason books still keep LIVE, PAPER and legacy rows apart, but no
     * book decides an exit any more: OutcomeGates answers from the coin's own trades only.
     */
    @Test fun theBooksStaySeparateAndDecideNothing() {
        val lane = "AUDIT_EXIT_HISTORY_BOOK"
        val reasons = listOf("TIME_EXIT")
        val modes = listOf(null, "LIVE", "PAPER")
        try {
            HoldDurationTracker.importState(mapOf("$lane:5" to List(100) { -6.0 }))
            ExitReasonTracker.importState(mapOf("$lane:TIME_EXIT" to List(25) { -6.0 }))
            repeat(100) { HoldDurationTracker.record(lane, 35L, -6.0, "PAPER") }
            repeat(25) { ExitReasonTracker.record(lane, "TIME_EXIT", -6.0, "PAPER") }
            repeat(100) { HoldDurationTracker.record(lane, 35L, -6.0, "LIVE") }
            repeat(25) { ExitReasonTracker.record(lane, "TIME_EXIT", -6.0, "LIVE") }
            val hold = HoldDurationTracker.exportState().filterKeys { it.startsWith(lane) }
            val exit = ExitReasonTracker.exportState().filterKeys { it.startsWith(lane) }
            assertEquals(setOf("$lane:5", "$lane@LIVE:5", "$lane@PAPER:5"), hold.keys)
            assertEquals(setOf("$lane:TIME_EXIT", "$lane@LIVE:TIME_EXIT", "$lane@PAPER:TIME_EXIT"), exit.keys)
            assertFalse("full losing books cut nothing", OutcomeGates.earlyExitOnOwnTape("AUDIT_MINT_NO_TRADES", 0.0))
            assertEquals("and extend nothing", 1.0, OutcomeGates.timeExitExtensionMult("AUDIT_MINT_NO_TRADES", 2.0), 0.0)
        } finally {
            HoldDurationTracker.importState(modes.associate { "${ExitHistoryBook9551.qualify(lane, it)}:5" to emptyList() })
            ExitReasonTracker.importState(modes.flatMap { mode ->
                reasons.map { "${ExitHistoryBook9551.qualify(lane, mode)}:$it" to emptyList<Double>() }
            }.toMap())
        }
    }
}
