package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AateAuditScratchBookIsolationTest {
    /**
     * superseded by V5.0.9787 (R251) — the flat-coin cut no longer reads the hold-bucket book or the scratch streak, so neither
     * book can start, delay or reset it: with no trade read for the coin the answer is no cut, whatever both books hold. The
     * books keep their own isolation (the streak below).
     */
    @Test fun noBookMovesTheFlatCoinCut() {
        for (testedPaper in listOf(false, true)) {
            val lane = "AUDIT_QUALITY_BOOK_$testedPaper"
            val bucket = "${ExitHistoryBook9551.qualify(lane, ExitHistoryBook9551.label(testedPaper))}:5"
            HoldDurationTracker.importState(mapOf(bucket to List(100) { -6.0 }))
            try {
                fun gate(mark: Double = 0.0) = OutcomeGates.earlyExitOnOwnTape("AUDIT_MINT_NO_TRADES_$testedPaper", mark)
                assertFalse("a losing bucket no longer cuts a flat coin", gate())
                repeat(4) { ScratchStreakRegistry.recordOutcome(lane, -0.25, isPaper = testedPaper) }
                assertFalse("nor does a scratch streak", gate())
                assertEquals(4, ScratchStreakRegistry.streakFor(lane, testedPaper))
                assertEquals("the other book keeps its own streak", 0, ScratchStreakRegistry.streakFor(lane, !testedPaper))
            } finally {
                ScratchStreakRegistry.reset(lane, true)
                ScratchStreakRegistry.reset(lane, false)
                HoldDurationTracker.importState(mapOf(bucket to emptyList()))
            }
        }
    }
}
