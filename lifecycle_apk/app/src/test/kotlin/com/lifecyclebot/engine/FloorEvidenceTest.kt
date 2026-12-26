package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class FloorEvidenceTest {
    @Test fun invalidClocksAreNotOldMarks() {
        assertEquals("MARK_CLOCK_MISSING", ExitAudit9497.rejectedMarkClock(0L, 6000L))
        assertEquals("MARK_CLOCK_FUTURE", ExitAudit9497.rejectedMarkClock(6001L, 6000L))
        assertEquals("MARK_OVER_5S", ExitAudit9497.rejectedMarkClock(999L, 6000L))
    }

    private fun row(vol: Double? = null, runner: Boolean = false, fresh: Boolean = true,
                    trigger: Long? = null, before: Double? = null) =
        ExitAudit9497.floorRow("mint|lot|10|1|2", 1200L, 1350L, 7.0, 15.0, 6.0,
            before, null, before, trigger, "EXPRESS", fresh, runner, true, vol, 6.0, 5.0, 6.0, 6.0, 0.25)

    @Test fun absentVolatilityIsDistinctFromObservedDefault() {
        assertTrue(row().contains("observedVol=MISSING usedVol=50.0"))
        assertTrue(row(50.0).contains("observedVol=50.0 usedVol=50.0"))
        assertTrue(row().contains("dynamic=6.0 fluid=5.0 candidate=6.0 policy=6.0"))
        assertTrue(row().contains("event=ARM evaluated=1350 trigger=NONE"))
        assertTrue(row(before = 5.0).contains("event=RAISE"))
    }

    @Test fun offerRetainsTriggerWithoutInventingCalculationOrReceipt() {
        val s = row(fresh = false, trigger = 900L, before = 6.0)
        assertTrue(s.contains("event=OFFER evaluated=1350 trigger=900"))
        assertTrue(s.endsWith("branch=REUSE"))
        assertFalse(s.contains("candidate="))
        assertTrue(row(runner = true).contains("branch=RUNNER"))
        assertFalse(row(runner = true).contains("dynamic="))
    }

    @Test fun retainedHistoryIsStillBounded() {
        val events = ExitAudit9497.Events(16)
        repeat(1000) { events.add(row(it.toDouble())) }
        val report = events.report()
        assertTrue(report.startsWith("observations=1000 retained=16"))
        assertFalse(report.contains("observedVol=983.0 "))
        assertTrue(report.contains("observedVol=984.0 "))
    }
}
