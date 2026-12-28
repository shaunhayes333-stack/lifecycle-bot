package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LabelHorizonWork9866
import com.lifecyclebot.engine.truth.SetupTimingGrades8528
import com.lifecyclebot.engine.truth.TrajectoryGrades8851
import org.junit.Assert.*
import org.junit.Test

class Aate9866LabelHorizonWorkTest {
    @Test fun unchangedBooksAndCoverageUnderPressure() {
        val now0 = 100_000L
        val legacyTiming = SetupTimingGrades8528.Book()
        val candidateTiming = SetupTimingGrades8528.Book()
        val legacyTraj = TrajectoryGrades8851.Book()
        val candidateTraj = TrajectoryGrades8851.Book()
        var callsOld = 0
        var callsNew = 0
        // Repeat 6,000 independent restored or new observation identities; every
        // source timestamp/eligibility/basis is shared by baseline and candidate.
        for (episode in 0 until 6000) {
            val plan = SetupTimingGrades8528.plan(if (episode % 2 == 0) "IGNITION_5M" else "BASE", "MC_SMALL")!!
            val timingOld = HashSet<Long>(); val timingNew = HashSet<Long>()
            val trajOld = HashSet<Long>(); val trajNew = HashSet<Long>()
            val basisAt = now0 + if (episode % 13 == 0) 80_000L else 1L
            val grace: (Long) -> Long = { (it / 2).coerceIn(60_000L, 5 * 60_000L) }
            for (minute in 0..120) {
                val now = now0 + minute * 5_000L
                val source = if (episode % 7 == 0 || minute % 31 == 0) 0L else now - if (episode % 5 == 0) 70_000L else 100L
                val gross = if (minute == 17) Double.NaN else (minute % 15 - 6).toDouble()
                val eligible = source > 0 && episode % 11 != 0
                val follow = episode % 3 == 0 && minute >= 100
                callsOld += 2
                legacyTiming.observe("MOONSHOT", plan, timingOld, now0, basisAt, source, now, eligible, gross)
                if (LabelHorizonWork9866.needed(plan.horizons, timingNew, now0, source, now, grace = SetupTimingGrades8528::grace)) {
                    callsNew++
                    candidateTiming.observe("MOONSHOT", plan, timingNew, now0, basisAt, source, now, eligible, gross)
                }
                val oldReads = legacyTraj.observe("MOONSHOT", "BASE", plan.setup, "MC_SMALL", trajOld, now0, basisAt, source, now, eligible, gross, follow, grace)
                val newReads = if (LabelHorizonWork9866.needed(TrajectoryGrades8851.HORIZONS, trajNew, now0, source, now,
                        if (follow) Long.MAX_VALUE else TrajectoryGrades8851.FIFTEEN_MIN, grace)) {
                    callsNew++
                    candidateTraj.observe("MOONSHOT", "BASE", plan.setup, "MC_SMALL", trajNew, now0, basisAt, source, now, eligible, gross, follow, grace)
                } else emptyList()
                if (oldReads != newReads || timingOld != timingNew || trajOld != trajNew) fail("Different horizon disposition")
            }
        }
        assertEquals(legacyTiming.encode(), candidateTiming.encode())
        assertEquals(legacyTraj.encode(), candidateTraj.encode())
        println("evidence/grade invocations: baseline=$callsOld candidate=$callsNew")
        assertTrue(callsNew < callsOld / 3)
    }

    @Test fun exactBoundaryAndLateReadCannotBeStarved() {
        val h = 60_000L; val g = { _:Long -> 30_000L }; val at = 1_000L
        val horizons = listOf(h)
        assertFalse(LabelHorizonWork9866.needed(horizons, emptySet(), at, 0, at + h + g(h), grace = g))
        assertTrue(LabelHorizonWork9866.needed(horizons, emptySet(), at, 0, at + h + g(h) + 1, grace = g))
        assertTrue(LabelHorizonWork9866.needed(horizons, emptySet(), at, at + h + g(h), at + 1_000_000, grace = g))
        assertFalse(LabelHorizonWork9866.needed(horizons, setOf(h), at, at + h + g(h), at + 1_000_000, grace = g))
        assertTrue(LabelHorizonWork9866.needed(horizons, emptySet(), 0, 0, 0, grace = g))
    }
}
