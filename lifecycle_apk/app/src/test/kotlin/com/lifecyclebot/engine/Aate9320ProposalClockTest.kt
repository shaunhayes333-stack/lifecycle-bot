package com.lifecyclebot.engine

import com.lifecyclebot.v3.eligibility.DGradeLooperTracker as Tracker
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

class Aate9320ProposalClockTest {
    @Before fun before() = Tracker.clear()
    @After fun after() = Tracker.clear()
    @Test fun delayed_old_proposals_do_not_hide_behind_a_newer_ring_head() {
        Tracker.recordProposal("mint", "C", 25, 200_000L)
        repeat(10) { Tracker.recordProposal("mint", "D", 5, 100L + it) }
        assertFalse(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 200_001L))
        assertEquals(1, Tracker.proposalCount8535("mint", 200_001L))
    }
    @Test fun capacity_keeps_latest_observations_when_older_callbacks_arrive_late() {
        repeat(10) { Tracker.recordProposal("mint", "D", 5, 200_000L + it) }
        repeat(80) { Tracker.recordProposal("mint", "C", 25, 100L + it) }
        assertTrue(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 200_010L))
        assertEquals(10, Tracker.proposalCount8535("mint", 200_010L))
    }
    @Test fun future_proposals_do_not_count_before_their_observation_time() {
        repeat(10) { Tracker.recordProposal("mint", "D", 5, 200_000L) }
        assertFalse(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 199_999L))
        assertEquals(0, Tracker.proposalCount8535("mint", 199_999L))
        assertTrue(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 200_000L))
    }
    @Test fun existing_window_grade_and_confidence_boundaries_are_unchanged() {
        repeat(9) { Tracker.recordProposal("mint", "D", 5, 100L) }
        assertFalse(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 100L))
        Tracker.recordProposal("mint", "D", 5, 100L)
        assertTrue(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 120_100L))
        assertFalse(Tracker.shouldBlockDGradeLooper("mint", "C", 5, 120_100L))
        assertFalse(Tracker.shouldBlockDGradeLooper("mint", "D", 15, 120_100L))
        assertFalse(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 120_101L))
        assertEquals(0, Tracker.proposalCount8535("mint", 120_101L))
    }
    @Test fun concurrent_late_callbacks_preserve_bounded_current_proposal_state() {
        val start = CountDownLatch(1); val failures = AtomicReference<Throwable?>()
        val workers = List(16) { worker -> Thread {
            try { start.await(); repeat(200) { index ->
                Tracker.recordProposal("mint", "D", 5, 200_000L + (worker * 200 + index))
                Tracker.shouldBlockDGradeLooper("mint", "D", 5, 204_000L)
            } } catch (t: Throwable) { failures.compareAndSet(null, t) }
        }.apply { start() } }
        start.countDown(); workers.forEach { it.join(10_000L); assertFalse(it.isAlive) }
        failures.get()?.let { throw AssertionError("worker failed", it) }
        assertEquals(64, Tracker.proposalCount8535("mint", 204_000L))
        assertTrue(Tracker.shouldBlockDGradeLooper("mint", "D", 5, 204_000L))
    }
}
