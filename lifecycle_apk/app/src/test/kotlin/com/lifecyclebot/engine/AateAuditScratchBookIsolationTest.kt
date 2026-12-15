package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AateAuditScratchBookIsolationTest {
    @Test fun onlyFourSameBookScratchesSuppressTheOptionalHoldBucketExit() {
        for (testedPaper in listOf(false, true)) {
            val lane = "AUDIT_QUALITY_BOOK_$testedPaper"
            val bucket = "${ExitHistoryBook9551.qualify(lane, ExitHistoryBook9551.label(testedPaper))}:5"
            HoldDurationTracker.importState(mapOf(bucket to List(100) { -6.0 }))
            try {
                fun gate(mark: Double = 0.0) = OutcomeGates.earlyExitByHoldBucket(lane, 35L, mark, testedPaper)
                assertTrue(gate())
                repeat(4) { ScratchStreakRegistry.recordOutcome(lane, -0.25, isPaper = !testedPaper) }
                assertTrue("the other book cannot delay this exit", gate())
                repeat(3) { ScratchStreakRegistry.recordOutcome(lane, 0.25, isPaper = testedPaper) }
                assertTrue("three scratches are below the four-close threshold", gate())
                ScratchStreakRegistry.recordOutcome(lane, -0.99, isPaper = testedPaper)
                assertFalse(gate())
                ScratchStreakRegistry.recordOutcome(lane, 10.0, isPaper = !testedPaper)
                assertFalse("the other book cannot reset a reached threshold", gate())
                ScratchStreakRegistry.recordOutcome(lane, 1.0, isPaper = testedPaper)
                assertTrue("the exact one-percent boundary resets the same book", gate())
                assertFalse("positive flat boundary remains excluded", gate(1.0))
                assertFalse("negative flat boundary remains excluded", gate(-1.0))
                assertEquals(0, ScratchStreakRegistry.streakFor(lane, testedPaper))
            } finally {
                ScratchStreakRegistry.reset(lane, true)
                ScratchStreakRegistry.reset(lane, false)
                HoldDurationTracker.importState(mapOf(bucket to emptyList()))
            }
        }
    }
}
