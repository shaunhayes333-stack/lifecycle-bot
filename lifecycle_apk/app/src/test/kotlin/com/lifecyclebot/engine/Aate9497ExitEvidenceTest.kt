package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9497ExitEvidenceTest {
    @Test fun onlyTwoDistinctMarksCanShowAnArmAndBreach() {
        val key = "mint9497|LIVE:mint9497:1:1|100|8|${System.nanoTime()}"
        val owner = RunnerDoctrine8584
        val start = System.currentTimeMillis()
        fun observe(offset: Long, pct: Double) = owner.trailDue8759(key, "SHITCOIN", pct, 46.0, start + offset)
        fun report() = owner.trailReport9497().lineSequence().first { it.contains("key=$key ") }
        assertFalse(observe(0,45.0))
        assertTrue(report().contains("last=WAIT_PAIR"))
        assertFalse(observe(0,-2.0))
        assertTrue(report().contains("repeats=1"))
        assertFalse(observe(31_000,44.0))
        assertTrue(report().contains("last=PAIR_GAP"))
        assertFalse(observe(32_000,43.0))
        val armed = report()
        assertTrue(armed.contains("pairPeakPct=43.0"))
        assertTrue(armed.contains("firstPairedArm=${start+32_000}"))
        assertEquals(armed,report())
        assertFalse(observe(33_000,0.5))
        assertTrue(observe(34_000,0.25))
        assertTrue(report().contains("lastBreach=${start+34_000}"))
        assertTrue(report().contains("last=TWO_MARK_BREACH"))
        assertFalse(observe(34_000,0.25))
    }

    @Test fun missingIdsAndMultipleMatchesStaySeparate() {
        val a = ExitAudit9497
        assertEquals("CANONICAL_READ_FAILED",a.source("",-1,""))
        assertEquals("NO_CANONICAL_MATCH",a.source("",0,""))
        assertEquals("AMBIGUOUS_MATCH",a.source("",2,""))
        assertEquals("MATCH_WITHOUT_ID",a.source("",1,""))
        assertEquals("RUNTIME_ID",a.source("lot",0,"lot"))
        assertEquals("UNIQUE_CANONICAL_ID",a.source("",1,"lot"))
    }

    @Test fun reportRetainsBoundedEvidenceAndNeverJoinsDifferentLots() {
        val rows = ExitAudit9497.Events(2)
        rows.add("old")
        rows.add("first")
        rows.add("second")
        assertEquals("observations=3 retained=2\n    first\n    second",rows.report())
        assertEquals(rows.report(),rows.report())
    }
}
